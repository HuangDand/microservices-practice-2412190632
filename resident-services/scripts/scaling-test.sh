#!/usr/bin/env bash
# Week-12 多实例扩容验证
# 验证对象：resident-service（业主档案，数据库 resident_db）
# 请求入口：统一网关 http://localhost:8080/api/residents
#
# 流程：单实例基线 → 双实例 → 停止原实例 → 恢复并缩容 → 数据一致性核对
# 从仓库根目录执行：bash scripts/scaling-test.sh
# 任一关键检查失败返回非零退出码；不清空已有业务数据，可重复运行。

set -uo pipefail

# 统一切到仓库根目录，保证 docker compose 能找到 compose.yaml
cd "$(dirname "$0")/.." || exit 1

PASS=0
FAIL=0
pass() { echo "[PASS] $1"; PASS=$((PASS + 1)); }
fail() { echo "[FAIL] $1"; FAIL=$((FAIL + 1)); }

# 读取 .env（去掉 Windows CRLF），便于直接拿到管理员密码等
if [ -f .env ]; then
    TMP_ENV="$(mktemp)"
    tr -d '\r' < .env > "${TMP_ENV}"
    set -a
    # shellcheck disable=SC1090
    . "${TMP_ENV}"
    set +a
    rm -f "${TMP_ENV}"
fi

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-admin123}"
RESIDENT_PREFIX="${RESIDENT_PREFIX:-resident-services-resident-service}"

TS="$(date +%s)"
FULL_NAME="扩容验证-${TS}"
PHONE="1${TS}"
TOKEN=""
BODY=""
HTTP_CODE=""
INSTANCE=""
HEALTHY_COUNT=0
ORIGINAL_INSTANCE=""

echo "============================================="
echo "  Week-12 resident-service 多实例扩容验证"
echo "  Gateway: ${GATEWAY_URL}"
echo "  实验标识: ${FULL_NAME} / ${PHONE}"
echo "============================================="

# ---------- 工具 ----------
# 等待 resident-service 容器数达到 expected 且全部 healthy
wait_healthy() {
    local expected="$1" deadline=$((SECONDS + 180)) count ok st cname
    HEALTHY_COUNT=0
    while [ ${SECONDS} -lt ${deadline} ]; do
        count=0
        ok=1
        while IFS= read -r cname; do
            [ -n "${cname}" ] || continue
            count=$((count + 1))
            st="$(docker inspect --format '{{.State.Health.Status}}' "${cname}" 2>/dev/null || echo unknown)"
            [ "${st}" = "healthy" ] || ok=0
        done < <(docker ps --filter "name=${RESIDENT_PREFIX}" --format '{{.Names}}')
        if [ "${count}" -eq "${expected}" ] && [ "${ok}" -eq 1 ]; then
            HEALTHY_COUNT=${count}
            return 0
        fi
        sleep 3
    done
    HEALTHY_COUNT=${count:-0}
    return 1
}

# GET /api/residents/{id}，结果写入 BODY / HTTP_CODE / INSTANCE
fetch_resident() {
    local id="$1" hdr tmp
    hdr="$(mktemp)"
    BODY="$(curl -s --max-time 10 -D "${hdr}" -H "Authorization: Bearer ${TOKEN}" \
        "${GATEWAY_URL}/api/residents/${id}")"
    HTTP_CODE="$(awk 'NR==1{print $2}' "${hdr}" | tr -d '\r')"
    INSTANCE="$(grep -i '^X-Instance-Id:' "${hdr}" | tr -d '\r' | sed 's/^[^:]*:[[:space:]]*//' | tr -d ' ')"
    rm -f "${hdr}"
}

# 校验响应体包含本次实验的关键字段
has_fields() {
    printf '%s' "${BODY}" | grep -q "\"fullName\":\"${FULL_NAME}\"" \
        && printf '%s' "${BODY}" | grep -q "\"phone\":\"${PHONE}\""
}

# ---------- 0) 就绪 ----------
echo
echo "--- 0/5 就绪检查 ---"
code="000"
deadline=$((SECONDS + 90))
while [ ${SECONDS} -lt ${deadline} ]; do
    code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "${GATEWAY_URL}/actuator/health" 2>/dev/null || echo 000)"
    [ "${code}" = "200" ] && break
    sleep 3
done
[ "${code}" = "200" ] && pass "Gateway 健康 UP" || fail "Gateway 未就绪 (HTTP ${code})"

TOKEN="$(curl -s -X POST "${GATEWAY_URL}/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"username\":\"${ADMIN_USERNAME}\",\"password\":\"${ADMIN_PASSWORD}\"}" \
    | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
[ -n "${TOKEN}" ] && pass "管理员登录成功" || fail "管理员登录失败"

# ---------- 1) 单实例基线 ----------
echo
echo "--- 1/5 单实例基线：扩缩到 1 并新建业务记录 ---"
docker compose up -d --no-recreate --scale resident-service=1 resident-service >/dev/null 2>&1 || true
if wait_healthy 1; then
    pass "resident-service 单实例健康（副本 ${HEALTHY_COUNT}）"
else
    fail "resident-service 单实例未就绪（副本 ${HEALTHY_COUNT}）"
fi

ORIGINAL_NAME="$(docker ps --filter "name=${RESIDENT_PREFIX}" --format '{{.Names}}' | head -n 1)"
ORIGINAL_CID="$(docker ps --filter "name=${RESIDENT_PREFIX}" --format '{{.ID}}' | head -n 1)"
[ -n "${ORIGINAL_CID}" ] && pass "记录原容器 ${ORIGINAL_NAME} (${ORIGINAL_CID})" \
                         || fail "未找到原容器"

create_resp="$(curl -s -D /dev/null -X POST "${GATEWAY_URL}/api/residents" \
    -H "Authorization: Bearer ${TOKEN}" \
    -H "Content-Type: application/json" \
    -d "{\"fullName\":\"${FULL_NAME}\",\"phone\":\"${PHONE}\",\"building\":\"扩容楼\",\"unitNumber\":\"701\"}")"
RID="$(printf '%s' "${create_resp}" | sed -n 's/.*"id":\([0-9]*\).*/\1/p')"
if [ -n "${RID}" ]; then
    pass "新建业主记录 id=${RID}"
else
    fail "新建业主失败: ${create_resp}"
fi

if [ -n "${RID}" ]; then
    fetch_resident "${RID}"
    if [ "${HTTP_CODE}" = "200" ] && has_fields; then
        ORIGINAL_INSTANCE="${INSTANCE}"
        pass "单实例读回原记录字段一致（处理实例 ${INSTANCE}）"
    else
        fail "单实例读回失败 HTTP=${HTTP_CODE}"
    fi
fi

# ---------- 2) 双实例运行 ----------
echo
echo "--- 2/5 扩容到双实例并验证请求分发 ---"
docker compose up -d --no-recreate --scale resident-service=2 resident-service >/dev/null 2>&1 || true
if wait_healthy 2; then
    pass "resident-service 双实例健康（副本 ${HEALTHY_COUNT}）"
else
    fail "resident-service 未达双实例健康（副本 ${HEALTHY_COUNT}）"
fi

declare -A HITS=()
distinct=0
ok_reads=0
total_reads=0
# 扩容后 Nacos 实例列表与网关负载均衡缓存都需要时间刷新，
# 因此持续轮询读取，最多等待 120 秒，直到请求命中两个不同实例。
deadline=$((SECONDS + 120))
while [ ${SECONDS} -lt ${deadline} ]; do
    for _ in $(seq 1 8); do
        fetch_resident "${RID}"
        total_reads=$((total_reads + 1))
        if [ "${HTTP_CODE}" = "200" ] && has_fields; then
            ok_reads=$((ok_reads + 1))
            if [ -n "${INSTANCE}" ]; then
                HITS["${INSTANCE}"]=$(( ${HITS["${INSTANCE}"]:-0} + 1 ))
            fi
        fi
        sleep 0.3
    done
    distinct="${#HITS[@]}"
    [ "${distinct}" -ge 2 ] && break
    sleep 3
done
[ "${ok_reads}" -ge 10 ] && pass "双实例下读取原记录成功 ${ok_reads}/${total_reads} 次" \
                         || fail "双实例下读取原记录仅成功 ${ok_reads}/${total_reads} 次"
if [ "${distinct}" -ge 2 ]; then
    pass "请求命中 ${distinct} 个不同实例（网关经注册发现分发）"
    for k in "${!HITS[@]}"; do
        echo "      -> ${k}  命中 ${HITS["${k}"]} 次"
    done
else
    fail "等待 120s 仍只命中 ${distinct} 个实例，未体现双实例分发"
fi

# ---------- 3) 停止原实例 ----------
echo
echo "--- 3/5 停止原实例，等待网关刷新后继续读写 ---"
if [ -z "${ORIGINAL_CID}" ]; then
    fail "无原容器可停止，跳过该阶段"
else
    docker stop "${ORIGINAL_CID}" >/dev/null 2>&1 || true
    echo "    已停止原容器 ${ORIGINAL_NAME}，等待注册与网关刷新（最多 150s）"
    recovered=0
    for _ in $(seq 1 50); do
        fetch_resident "${RID}"
        if [ "${HTTP_CODE}" = "200" ] && has_fields; then
            recovered=1
            break
        fi
        sleep 3
    done
    if [ "${recovered}" -eq 1 ]; then
        pass "原实例停止后仍能读取原记录（处理实例 ${INSTANCE}）"
        if [ -n "${INSTANCE}" ] && [ "${INSTANCE}" != "${ORIGINAL_INSTANCE}" ]; then
            pass "剩余实例与原实例不同：${INSTANCE}（原 ${ORIGINAL_INSTANCE}）"
        else
            fail "剩余实例标识未变化：${INSTANCE}（原 ${ORIGINAL_INSTANCE}）"
        fi
    else
        fail "原实例停止后无法读取原记录（最后 HTTP=${HTTP_CODE}）"
    fi

    # 新建记录同样要避开网关缓存刷新的窗口：单次请求可能被转发到已停止实例而返回 500，
    # 因此重试最多 90 秒；若返回 400（手机号已登记）说明上一轮实际已写入，按手机号查回。
    PHONE2="2${TS}"
    RID2=""
    last_body=""
    deadline=$((SECONDS + 90))
    while [ ${SECONDS} -lt ${deadline} ]; do
        create2="$(curl -s -w '\n%{http_code}' -X POST "${GATEWAY_URL}/api/residents" \
            -H "Authorization: Bearer ${TOKEN}" \
            -H "Content-Type: application/json" \
            -d "{\"fullName\":\"${FULL_NAME}-stop\",\"phone\":\"${PHONE2}\",\"building\":\"扩容楼\",\"unitNumber\":\"702\"}")"
        code2="$(printf '%s' "${create2}" | tail -n 1)"
        last_body="$(printf '%s' "${create2}" | sed '$d')"
        if [ "${code2}" = "201" ]; then
            RID2="$(printf '%s' "${last_body}" | sed -n 's/.*"id":\([0-9]*\).*/\1/p')"
            break
        fi
        if [ "${code2}" = "400" ]; then
            RID2="$(curl -s "${GATEWAY_URL}/api/residents?keyword=${PHONE2}" \
                -H "Authorization: Bearer ${TOKEN}" \
                | sed -n 's/.*"id":\([0-9]*\).*/\1/p' | head -n 1)"
            [ -n "${RID2}" ] && break
        fi
        sleep 3
    done
    [ -n "${RID2}" ] && pass "剩余实例新建记录成功 id=${RID2}" \
                     || fail "剩余实例新建记录失败: ${last_body}"

    if [ -n "${RID2:-}" ]; then
        fetch_resident "${RID2}"
        if [ "${HTTP_CODE}" = "200" ] && printf '%s' "${BODY}" | grep -q "\"fullName\":\"${FULL_NAME}-stop\""; then
            pass "剩余实例读回新记录字段一致（处理实例 ${INSTANCE}）"
        else
            fail "剩余实例读回新记录失败 HTTP=${HTTP_CODE}"
        fi
    fi
fi

# ---------- 4) 恢复并缩容 ----------
echo
echo "--- 4/5 恢复原实例并缩容至单实例 ---"
if [ -n "${ORIGINAL_CID}" ]; then
    docker start "${ORIGINAL_CID}" >/dev/null 2>&1 || true
fi
docker compose up -d --no-recreate --scale resident-service=1 resident-service >/dev/null 2>&1 || true
if wait_healthy 1; then
    pass "已恢复单实例（副本 ${HEALTHY_COUNT}）"
else
    fail "缩容至单实例失败（副本 ${HEALTHY_COUNT}）"
fi

# ---------- 5) 缩容后数据核对 ----------
echo
echo "--- 5/5 缩容后核对两条记录（等待网关刷新，最多 120s） ---"
deadline=$((SECONDS + 120))
ok_original=0
while [ ${SECONDS} -lt ${deadline} ]; do
    fetch_resident "${RID}"
    if [ "${HTTP_CODE}" = "200" ] && has_fields; then
        ok_original=1
        break
    fi
    sleep 3
done
if [ "${ok_original}" -eq 1 ]; then
    pass "原记录仍在：id=${RID} phone=${PHONE}（处理实例 ${INSTANCE}）"
else
    fail "缩容后原记录丢失或字段不一致 HTTP=${HTTP_CODE}"
fi

if [ -n "${RID2:-}" ]; then
    deadline=$((SECONDS + 120))
    ok_new=0
    while [ ${SECONDS} -lt ${deadline} ]; do
        fetch_resident "${RID2}"
        if [ "${HTTP_CODE}" = "200" ] && printf '%s' "${BODY}" | grep -q "\"fullName\":\"${FULL_NAME}-stop\""; then
            ok_new=1
            break
        fi
        sleep 3
    done
    if [ "${ok_new}" -eq 1 ]; then
        pass "停原实例期间新建的记录仍在：id=${RID2}（处理实例 ${INSTANCE}）"
    else
        fail "停原实例期间新建的记录丢失或字段不一致 HTTP=${HTTP_CODE}"
    fi
fi

# ---------- 汇总 ----------
echo
echo "============================================="
echo "  原容器: ${ORIGINAL_NAME:-未记录} (${ORIGINAL_CID:-无})"
echo "  原记录: id=${RID:-无}  fullName=${FULL_NAME}  phone=${PHONE}"
echo "  新增记录: id=${RID2:-未创建}"
echo "  PASS=${PASS}  FAIL=${FAIL}"
echo "============================================="
[ "${FAIL}" -eq 0 ]
