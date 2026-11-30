#!/usr/bin/env bash
# Week-10 动态配置验证
# 证明：修改 Nacos 中的业务参数后，服务无需重启、无需重新打包即可生效。
# 必须从仓库根目录执行：
#   export NACOS_PASSWORD=...
#   bash scripts/config-test.sh

set -uo pipefail

PASS=0
FAIL=0
pass() { echo "[PASS] $1"; PASS=$((PASS + 1)); }
fail() { echo "[FAIL] $1"; FAIL=$((FAIL + 1)); }

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
NACOS_URL="${NACOS_URL:-http://localhost:18848}"
NACOS_USERNAME="${NACOS_USERNAME:-nacos}"
NACOS_PASSWORD="${NACOS_PASSWORD:?请先 export NACOS_PASSWORD}"
NACOS_GROUP="${NACOS_GROUP:-PERSONAL_GROUP}"
NACOS_NAMESPACE="${NACOS_NAMESPACE:-public}"
APP_ENV="${APP_ENV:-dev}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-admin123}"

RESIDENT_DB_CONTAINER="${RESIDENT_DB_CONTAINER:-resident-services-resident-db-1}"
RESIDENT_DB_USER="${RESIDENT_DB_USER:-resident_user}"
RESIDENT_DB_PASSWORD="${RESIDENT_DB_PASSWORD:-resident-pass-123}"
RESIDENT_DB_NAME="${RESIDENT_DB_NAME:-resident_db}"

TOKEN=""
NTOKEN=""

echo "============================================="
echo "  Week-10 动态配置验证"
echo "  Gateway: ${GATEWAY_URL}  |  环境: ${APP_ENV}"
echo "============================================="

# ---------- Nacos 工具 ----------
nacos_login() {
    curl -s -X POST "${NACOS_URL}/nacos/v3/auth/user/login" \
        -d "username=${NACOS_USERNAME}" \
        --data-urlencode "password=${NACOS_PASSWORD}" \
        | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p'
}

nacos_publish_limit() {
    local val="$1"
    local src="config/nacos/${APP_ENV}/repair-service.yaml"
    local tmp
    tmp="$(mktemp)"
    sed "s/max-open-tickets-per-resident: .*/max-open-tickets-per-resident: ${val}/" "${src}" > "${tmp}"
    curl -s -X POST "${NACOS_URL}/nacos/v3/admin/cs/config?accessToken=${NTOKEN}" \
        --data-urlencode "dataId=repair-service-${APP_ENV}.yaml" \
        --data-urlencode "groupName=${NACOS_GROUP}" \
        --data-urlencode "namespaceId=${NACOS_NAMESPACE}" \
        --data-urlencode "type=yaml" \
        --data-urlencode "content@${tmp}" > /dev/null
    rm -f "${tmp}"
}

feature_limit() {
    curl -s "${GATEWAY_URL}/api/repair-tickets/config/feature" \
        -H "Authorization: Bearer ${TOKEN}" \
        | sed -n 's/.*"maxOpenTicketsPerResident":\([0-9]*\).*/\1/p'
}

create_ticket_code() {
    local label="$1"
    curl -s -o /dev/null -w '%{http_code}' -X POST "${GATEWAY_URL}/api/repair-tickets" \
        -H "Authorization: Bearer ${TOKEN}" \
        -H "Content-Type: application/json" \
        -d "{\"title\":\"${label}\",\"description\":\"cfg-test\",\"location\":\"lab\",\"residentId\":${RID}}"
}

# ---------- 0) 就绪检查 ----------
echo
echo "--- 0/5 就绪检查 ---"
deadline=$((SECONDS + 90))
code="000"
while [ ${SECONDS} -lt ${deadline} ]; do
    code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "${GATEWAY_URL}/actuator/health" 2>/dev/null || echo 000)"
    [ "${code}" = "200" ] && break
    sleep 3
done
[ "${code}" = "200" ] && pass "Gateway 健康 UP" || fail "Gateway 未就绪 (HTTP ${code})"

NTOKEN="$(nacos_login)"
[ -n "${NTOKEN}" ] && pass "Nacos 登录成功" || fail "Nacos 登录失败"

TOKEN="$(curl -s -X POST "${GATEWAY_URL}/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"username\":\"${ADMIN_USERNAME}\",\"password\":\"${ADMIN_PASSWORD}\"}" \
    | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
[ -n "${TOKEN}" ] && pass "管理员登录成功" || fail "管理员登录失败"

# ---------- 1) 确认 Data ID 存在 ----------
echo
echo "--- 1/5 Nacos Data ID 检查 ---"
for e in dev test; do
    resp="$(curl -s "${NACOS_URL}/nacos/v3/client/cs/config?dataId=repair-service-${e}.yaml&groupName=${NACOS_GROUP}&namespaceId=${NACOS_NAMESPACE}&accessToken=${NTOKEN}")"
    if printf '%s' "${resp}" | grep -q '"success":true'; then
        pass "Data ID 可读取: repair-service-${e}.yaml"
    else
        fail "Data ID 缺失: repair-service-${e}.yaml"
    fi
done

# ---------- 2) 准备业主 ----------
echo
echo "--- 2/5 准备测试业主 ---"
TEST_PHONE="1$(date +%s)"
RID="$(docker exec "${RESIDENT_DB_CONTAINER}" mysql -N -B \
    -u"${RESIDENT_DB_USER}" -p"${RESIDENT_DB_PASSWORD}" "${RESIDENT_DB_NAME}" \
    -e "insert into residents(full_name,phone,building,unit_number,created_at)
        values('动态配置验证','${TEST_PHONE}','测试楼','101',now(3));
        select last_insert_id();" 2>/dev/null | tail -n 1)"
if [ -n "${RID}" ]; then
    pass "业主就绪 id=${RID}"
else
    fail "业主写入失败"
fi

# ---------- 3) 当前上限应拦截 ----------
echo
echo "--- 3/5 当前上限生效验证 ---"
LIMIT="$(feature_limit)"
if [ -n "${LIMIT}" ]; then
    pass "服务读取到上限 maxOpenTicketsPerResident=${LIMIT}"
else
    fail "无法读取上限"
    LIMIT=2
fi

ok_count=0
for i in $(seq 1 "${LIMIT}"); do
    c="$(create_ticket_code "cfg-${i}")"
    [ "${c}" = "201" ] && ok_count=$((ok_count + 1))
done
[ "${ok_count}" -eq "${LIMIT}" ] && pass "前 ${LIMIT} 个工单全部创建成功" \
                                 || fail "前 ${LIMIT} 个工单仅 ${ok_count} 个成功"

over="$(create_ticket_code "cfg-over")"
[ "${over}" = "409" ] && pass "超出上限被拒绝 (HTTP 409)" \
                      || fail "超出上限未被拒绝 (期望 409, 实际 ${over})"

# ---------- 4) 改 Nacos 配置，不重启服务 ----------
echo
echo "--- 4/5 修改 Nacos 配置并等待生效 ---"
NEW_LIMIT=$((LIMIT + 2))
nacos_publish_limit "${NEW_LIMIT}"

now=""
for _ in $(seq 1 30); do
    now="$(feature_limit)"
    [ "${now}" = "${NEW_LIMIT}" ] && break
    sleep 2
done
[ "${now}" = "${NEW_LIMIT}" ] && pass "配置热更新生效：上限 ${LIMIT} -> ${NEW_LIMIT}（未重启）" \
                              || fail "配置未热更新（当前 ${now}，期望 ${NEW_LIMIT}）"

after="$(create_ticket_code "cfg-after")"
[ "${after}" = "201" ] && pass "放宽上限后同一业主可继续创建 (HTTP 201)" \
                       || fail "放宽上限后仍无法创建 (期望 201, 实际 ${after})"

# ---------- 5) 恢复配置 ----------
echo
echo "--- 5/5 恢复配置 ---"
nacos_publish_limit "${LIMIT}"
restored=""
for _ in $(seq 1 20); do
    restored="$(feature_limit)"
    [ "${restored}" = "${LIMIT}" ] && break
    sleep 2
done
[ "${restored}" = "${LIMIT}" ] && pass "配置已恢复为 ${LIMIT}" \
                               || fail "配置恢复失败（当前 ${restored}）"

echo
echo "============================================="
echo "  PASS=${PASS}  FAIL=${FAIL}"
echo "============================================="
[ "${FAIL}" -eq 0 ]
