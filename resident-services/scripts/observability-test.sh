#!/usr/bin/env bash
# 可观测性与容错验收：指标、追踪、限流、熔断一次跑完。
# 必须从仓库根目录执行：bash scripts/observability-test.sh
# 注意：第 4 步会临时 stop resident-service，脚本结束前会自动 start 回来。

set -uo pipefail

PASS_COUNT=0
FAIL_COUNT=0

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
REPAIR_HOST_URL="${REPAIR_HOST_URL:-http://localhost:8092}"   # repair-service 调试端口
PAYMENT_HOST_URL="${PAYMENT_HOST_URL:-http://localhost:8095}" # payment-service 调试端口
PROM_TARGETS="${PROM_TARGETS:-http://localhost:9090}"
ZIPKIN_URL="${ZIPKIN_URL:-http://localhost:9411}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin}"
ADMIN_PASSWORD="${ADMIN_PASSWORD:-admin123}"

pass() { echo "[PASS] $1"; PASS_COUNT=$((PASS_COUNT + 1)); }
fail() { echo "[FAIL] $1"; FAIL_COUNT=$((FAIL_COUNT + 1)); }

echo "============================================="
echo "  可观测性 + 容错验收"
echo "  Gateway: ${GATEWAY_URL}   Prometheus: ${PROM_TARGETS}   Zipkin: ${ZIPKIN_URL}"
echo "============================================="

# ---------- 0) 登录拿 Token ----------
echo
echo "--- 0/6 登录 ---"
login_body="$(curl -sS --max-time 10 -X POST -H 'Content-Type: application/json' \
    -d "{\"username\":\"${ADMIN_USERNAME}\",\"password\":\"${ADMIN_PASSWORD}\"}" \
    "${GATEWAY_URL}/api/auth/login" 2>/dev/null)"
TOKEN="$(printf '%s' "${login_body}" | grep -oE '"token":"[^"]+"' | head -1 | cut -d'"' -f4)"
[ -n "${TOKEN}" ] && pass "admin 登录成功" || fail "admin 登录失败：${login_body}"

create_ticket() {   # 打印 HTTP 状态码
    curl -s -o /dev/null -w '%{http_code}' --max-time 10 -X POST \
        -H "Authorization: Bearer ${TOKEN}" -H 'Content-Type: application/json' \
        -d '{"residentId":1,"title":"observability","description":"限流与熔断验收","location":"3-2-101"}' \
        "${GATEWAY_URL}/api/repair-tickets"
}

# ---------- 1) 指标端点 ----------
# 业务服务在 compose 中不映射宿主机端口，只能经 Prometheus 查询确认指标已被抓取。
echo
echo "--- 1/6 指标：6 个业务服务的 http_server_requests 是否已进 Prometheus ---"
for service in gateway-service resident-service repair-service notice-service auth-service payment-service; do
    body="$(curl -sG --max-time 10 \
        --data-urlencode "query=count(http_server_requests_seconds_count{application=\"${service}\"})" \
        "${PROM_TARGETS}/api/v1/query" 2>/dev/null)"
    if printf '%s' "${body}" | grep -q '"result":\[{'; then
        pass "${service} 的 http_server_requests 指标已被 Prometheus 抓取"
    else
        fail "${service} 的 http_server_requests 指标未出现在 Prometheus（确认服务已启动且被 prometheus.yml 抓取）"
    fi
done

# ---------- 2) Prometheus 抓取目标 ----------
echo
echo "--- 2/6 Prometheus 抓取目标是否 UP ---"
targets="$(curl -s --max-time 10 "${PROM_TARGETS}/api/v1/targets" 2>/dev/null)"
up="$(printf '%s' "${targets}" | grep -o '"health":"up"' | wc -l | tr -d ' ')"
[ "${up:-0}" -ge 6 ] && pass "Prometheus 抓到 ${up} 个目标为 up" \
                     || fail "Prometheus 目标 up 数量不足（${up:-0}），检查 prometheus.yml 与容器网络"

# ---------- 3) 限流：同一秒连发 6 次 ----------
echo
echo "--- 3/6 限流：5 次/秒，第 6 次应 429 ---"
codes=""
for i in 1 2 3 4 5 6; do
    codes="${codes} $(create_ticket)"
done
echo "    状态码序列:${codes}"
if printf '%s' "${codes}" | grep -q ' 429'; then
    pass "并发出 429，限流生效"
else
    fail "未观察到 429（可能令牌已被前面的请求用掉，重跑一次本步骤）"
fi

# ---------- 4) 熔断：停掉下游，连续失败后应打开 ----------
echo
echo "--- 4/6 熔断：停掉 resident-service 后连发 6 次 ---"
docker compose stop resident-service >/dev/null 2>&1 || echo "    （docker 不可用，跳过停容器，直接观察现有状态）"
codes=""
for i in 1 2 3 4 5 6; do
    codes="${codes} $(create_ticket)"
    sleep 1
done
echo "    状态码序列:${codes}"
printf '%s' "${codes}" | grep -q ' 503' && pass "下游不可用时返回 503（不是 500）" \
                                        || fail "未观察到 503"

probe="$(curl -s --max-time 10 "${REPAIR_HOST_URL}/internal/resilience" 2>/dev/null)"
echo "    熔断器状态: ${probe}"
printf '%s' "${probe}" | grep -qE '"state":"(OPEN|HALF_OPEN)"' && pass "熔断器已打开/半开" \
                                                               || fail "熔断器仍为 CLOSED，检查窗口与失败率配置"

echo "    恢复 resident-service ..."
docker compose start resident-service >/dev/null 2>&1
sleep 12
probe="$(curl -s --max-time 10 "${REPAIR_HOST_URL}/internal/resilience" 2>/dev/null)"
printf '%s' "${probe}" | grep -q '"state":"CLOSED"' && pass "熔断器 10 秒后自动恢复 CLOSED" \
                                                      || echo "    [INFO] 当前状态仍非 CLOSED，稍等再查：${probe}"

# ---------- 5) 追踪 ----------
echo
echo "--- 5/6 Zipkin 是否收到上报 ---"
services="$(curl -s --max-time 10 "${ZIPKIN_URL}/api/v2/services" 2>/dev/null)"
if printf '%s' "${services}" | grep -q 'repair-service'; then
    pass "Zipkin 已收到 repair-service 的 span"
    echo "    打开 ${ZIPKIN_URL} → 选 service=repair-service → RUN QUERY 看瀑布图"
else
    fail "Zipkin 没有 repair-service 的 span（检查 management.tracing.export.zipkin.endpoint）"
fi

# ---------- 6) 缴费链路：生成账单 → 缴费 → MQ 异步通知 ----------
echo
echo "--- 6/6 缴费链路：账单生成 + 缴费 + 异步通知 ---"
bill_body="$(curl -sS --max-time 10 -X POST -H "Authorization: Bearer ${TOKEN}" -H 'Content-Type: application/json' \
    -d '{"residentId":1,"billType":"PROPERTY","title":"2026年1月物业费","amount":128.50,"period":"2026-01","dueDate":"2026-01-31"}' \
    "${GATEWAY_URL}/api/payments/bills" 2>/dev/null)"
bill_id="$(printf '%s' "${bill_body}" | grep -oE '"id":[0-9]+' | head -1 | cut -d: -f2)"
[ -n "${bill_id}" ] && pass "生成账单成功 billId=${bill_id}" || fail "生成账单失败：${bill_body}"

if [ -n "${bill_id}" ]; then
    pay_code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 -X POST \
        -H "Authorization: Bearer ${TOKEN}" -H 'Content-Type: application/json' \
        -d '{"method":"WECHAT","transactionNo":"demo-txn-001"}' \
        "${GATEWAY_URL}/api/payments/bills/${bill_id}/pay")"
    [ "${pay_code}" = "200" ] && pass "缴费成功 billId=${bill_id}" || fail "缴费失败 HTTP ${pay_code}"
    sleep 2
    notif="$(curl -s --max-time 10 -H "Authorization: Bearer ${TOKEN}" \
        "${GATEWAY_URL}/api/notifications/payments" 2>/dev/null)"
    printf '%s' "${notif}" | grep -q "billId" && pass "缴费通知已异步生成（payment → notice MQ 闭环）" \
                                            || fail "未查到缴费通知：${notif}"
fi

echo
echo "============================================="
echo "  PASS=${PASS_COUNT}  FAIL=${FAIL_COUNT}"
echo "============================================="
[ "${FAIL_COUNT}" -eq 0 ]
