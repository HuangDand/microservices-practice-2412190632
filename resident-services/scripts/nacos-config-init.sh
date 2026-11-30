#!/usr/bin/env bash
# 将 config/nacos/<env>/*.yaml 发布到 Nacos Config
# Data ID 规则：<服务名>-<env>.yaml，Group 默认 PERSONAL_GROUP
# 用法：
#   export NACOS_PASSWORD=...
#   bash scripts/nacos-config-init.sh dev
#   bash scripts/nacos-config-init.sh all

set -uo pipefail

NACOS_URL="${NACOS_URL:-http://localhost:18848}"
NACOS_USERNAME="${NACOS_USERNAME:-nacos}"
NACOS_PASSWORD="${NACOS_PASSWORD:?请先 export NACOS_PASSWORD}"
NACOS_GROUP="${NACOS_GROUP:-PERSONAL_GROUP}"
NACOS_NAMESPACE="${NACOS_NAMESPACE:-public}"

PASS=0
FAIL=0

login() {
    curl -s -X POST "${NACOS_URL}/nacos/v3/auth/user/login" \
        -d "username=${NACOS_USERNAME}" \
        --data-urlencode "password=${NACOS_PASSWORD}" \
        | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p'
}

publish_env() {
    local env="$1"
    local dir="config/nacos/${env}"
    if [ ! -d "${dir}" ]; then
        echo "[SKIP] ${dir} 不存在"
        return
    fi
    echo "--- 发布环境: ${env} ---"
    for f in "${dir}"/*.yaml; do
        [ -e "${f}" ] || continue
        local service dataid resp
        service="$(basename "${f}" .yaml)"
        dataid="${service}-${env}.yaml"
        resp="$(curl -s -X POST \
            "${NACOS_URL}/nacos/v3/admin/cs/config?accessToken=${TOKEN}" \
            --data-urlencode "dataId=${dataid}" \
            --data-urlencode "groupName=${NACOS_GROUP}" \
            --data-urlencode "namespaceId=${NACOS_NAMESPACE}" \
            --data-urlencode "type=yaml" \
            --data-urlencode "content@${f}")"
        if printf '%s' "${resp}" | grep -q '"code":0'; then
            echo "[PASS] ${dataid}"
            PASS=$((PASS + 1))
        else
            echo "[FAIL] ${dataid} -> ${resp}"
            FAIL=$((FAIL + 1))
        fi
    done
}

TOKEN="$(login)"
if [ -z "${TOKEN}" ]; then
    echo "[FAIL] Nacos 登录失败，请检查 NACOS_USERNAME / NACOS_PASSWORD"
    exit 1
fi

TARGET="${1:-dev}"
case "${TARGET}" in
    dev | test) publish_env "${TARGET}" ;;
    all)
        publish_env dev
        publish_env test
        ;;
    *)
        echo "用法: $0 [dev|test|all]"
        exit 1
        ;;
esac

echo
echo "PASS=${PASS} FAIL=${FAIL}"
[ "${FAIL}" -eq 0 ]
