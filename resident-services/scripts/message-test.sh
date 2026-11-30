#!/usr/bin/env bash
# Week-11 RabbitMQ 端到端验证
# 证明：创建报修工单 → repair-service 发布领域事件 → notice-service 异步消费并生成通知。
# 从仓库根目录执行：
#   bash scripts/message-test.sh
# 如需指定凭据：
#   export RABBITMQ_PASSWORD=... ; bash scripts/message-test.sh

set -uo pipefail

PASS=0
FAIL=0
pass() { echo "[PASS] $1"; PASS=$((PASS + 1)); }
fail() { echo "[FAIL] $1"; FAIL=$((FAIL + 1)); }

# 读取 .env（去掉 Windows CRLF，避免变量值尾部带 \r）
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
RABBITMQ_MGMT_URL="${RABBITMQ_MGMT_URL:-http://localhost:15672}"
RABBITMQ_USERNAME="${RABBITMQ_USERNAME:-resident}"
RABBITMQ_PASSWORD="${RABBITMQ_PASSWORD:-resident-mq-pass-123}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-admin123}"

RESIDENT_DB_CONTAINER="${RESIDENT_DB_CONTAINER:-resident-services-resident-db-1}"
RESIDENT_DB_USER="${RESIDENT_DB_USER:-resident_user}"
RESIDENT_DB_PASSWORD="${RESIDENT_DB_PASSWORD:-resident-pass-123}"
RESIDENT_DB_NAME="${RESIDENT_DB_NAME:-resident_db}"

QUEUE="notice.repair-ticket-created.queue"
DLQ="notice.repair-ticket-created.dlq"
TOKEN=""

echo "============================================="
echo "  Week-11 RabbitMQ 异步消息验证"
echo "  Gateway: ${GATEWAY_URL}  |  RabbitMQ: ${RABBITMQ_MGMT_URL}"
echo "  队列: ${QUEUE}"
echo "============================================="

notif_list() {
    curl -s "${GATEWAY_URL}/api/notifications" -H "Authorization: Bearer ${TOKEN}"
}

notif_count() {
    notif_list | grep -o '"ticketId"' | wc -l | tr -d ' '
}

# ---------- 0) 就绪检查 ----------
echo
echo "--- 0/4 就绪检查 ---"
code="000"
deadline=$((SECONDS + 90))
while [ ${SECONDS} -lt ${deadline} ]; do
    code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "${GATEWAY_URL}/actuator/health" 2>/dev/null || echo 000)"
    [ "${code}" = "200" ] && break
    sleep 3
done
[ "${code}" = "200" ] && pass "Gateway 健康 UP" || fail "Gateway 未就绪 (HTTP ${code})"

mq="$(curl -s -o /dev/null -w '%{http_code}' -u "${RABBITMQ_USERNAME}:${RABBITMQ_PASSWORD}" "${RABBITMQ_MGMT_URL}/api/overview" 2>/dev/null || echo 000)"
[ "${mq}" = "200" ] && pass "RabbitMQ 管理接口可访问" || fail "RabbitMQ 管理接口不可访问 (HTTP ${mq})"

TOKEN="$(curl -s -X POST "${GATEWAY_URL}/api/auth/login" \
    -H "Content-Type: application/json" \
    -d "{\"username\":\"${ADMIN_USERNAME}\",\"password\":\"${ADMIN_PASSWORD}\"}" \
    | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')"
[ -n "${TOKEN}" ] && pass "管理员登录成功" || fail "管理员登录失败"

# ---------- 1) 准备业主并记录通知基线 ----------
echo
echo "--- 1/4 准备测试数据 ---"
TEST_PHONE="1$(date +%s)"
RID="$(docker exec "${RESIDENT_DB_CONTAINER}" mysql -N -B \
    -u"${RESIDENT_DB_USER}" -p"${RESIDENT_DB_PASSWORD}" "${RESIDENT_DB_NAME}" \
    -e "insert into residents(full_name,phone,building,unit_number,created_at)
        values('消息验证','${TEST_PHONE}','测试楼','202',now(3));
        select last_insert_id();" 2>/dev/null | tail -n 1)"
if [ -n "${RID}" ]; then
    pass "业主就绪 id=${RID}"
else
    fail "业主写入失败"
fi

before_count="$(notif_count)"
echo "    当前通知条数: ${before_count}"

# ---------- 2) 创建工单，触发事件 ----------
echo
echo "--- 2/4 创建报修工单（触发领域事件） ---"
resp="$(curl -s -X POST "${GATEWAY_URL}/api/repair-tickets" \
    -H "Authorization: Bearer ${TOKEN}" \
    -H "Content-Type: application/json" \
    -d "{\"title\":\"消息验证工单\",\"description\":\"验证 RabbitMQ 异步通知\",\"location\":\"测试楼202\",\"residentId\":${RID}}")"
TID="$(printf '%s' "${resp}" | sed -n 's/.*"id":\([0-9]*\).*/\1/p')"
if [ -n "${TID}" ]; then
    pass "创建工单成功 ticketId=${TID}"
else
    fail "创建工单失败: ${resp}"
fi

# ---------- 3) 验证队列与异步消费 ----------
echo
echo "--- 3/4 验证队列与异步消费 ---"
qcode="$(curl -s -o /dev/null -w '%{http_code}' -u "${RABBITMQ_USERNAME}:${RABBITMQ_PASSWORD}" \
    "${RABBITMQ_MGMT_URL}/api/queues/%2F/${QUEUE}" 2>/dev/null || echo 000)"
[ "${qcode}" = "200" ] && pass "业务队列存在: ${QUEUE}" || fail "业务队列不存在 (HTTP ${qcode})"

dcode="$(curl -s -o /dev/null -w '%{http_code}' -u "${RABBITMQ_USERNAME}:${RABBITMQ_PASSWORD}" \
    "${RABBITMQ_MGMT_URL}/api/queues/%2F/${DLQ}" 2>/dev/null || echo 000)"
[ "${dcode}" = "200" ] && pass "死信队列存在: ${DLQ}" || fail "死信队列不存在 (HTTP ${dcode})"

found=0
elapsed=0
for _ in $(seq 1 30); do
    if [ -n "${TID}" ] && notif_list | grep -q "\"ticketId\":${TID}"; then
        found=1
        break
    fi
    sleep 2
    elapsed=$((elapsed + 2))
done
[ "${found}" = "1" ] && pass "异步通知已生成 ticketId=${TID}（约 ${elapsed}s，未同步返回）" \
                     || fail "等待 60s 仍未收到通知 ticketId=${TID}"

after_count="$(notif_count)"
if [ "${after_count}" -eq $((before_count + 1)) ]; then
    pass "通知条数 ${before_count} -> ${after_count}"
else
    fail "通知条数未按预期增加（${before_count} -> ${after_count}）"
fi

# ---------- 4) 日志证据 ----------
echo
echo "--- 4/4 服务日志证据 ---"
if docker compose logs --no-color --tail 300 repair-service 2>/dev/null | grep -q "发送工单创建事件"; then
    pass "repair-service 日志存在事件发送记录"
else
    fail "repair-service 日志未找到事件发送记录"
fi

if docker compose logs --no-color --tail 300 notice-service 2>/dev/null | grep -q "通知已生成"; then
    pass "notice-service 日志存在事件消费记录"
else
    fail "notice-service 日志未找到事件消费记录"
fi

echo
echo "============================================="
echo "  PASS=${PASS}  FAIL=${FAIL}"
echo "============================================="
[ "${FAIL}" -eq 0 ]
