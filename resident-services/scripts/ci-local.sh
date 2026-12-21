#!/usr/bin/env bash
# 本地等价的 CI：本机没装 Maven 时，用 Docker 完成同样的「编译 + 单测 + 打包 + 镜像构建」。
# 与 .github/workflows/ci.yml 一一对应，答辩现场只需跑这一条命令。
set -euo pipefail
cd "$(dirname "$0")/.."

SERVICES="gateway-service auth-service resident-service repair-service notice-service payment-service"
MVN_IMAGE="maven:3.9.16-eclipse-temurin-25"

echo "==> [1/5] 校验 compose 编排"
docker compose config --quiet
echo "    OK：编排文件与 .env 变量均可解析"

echo "==> [2/5] 单元测试 + 打包（等价 mvn verify，依赖缓存在 resident-m2 卷）"
for svc in $SERVICES; do
  echo "--> $svc"
  docker run --rm \
    -v "$PWD/services/$svc":/ws \
    -v resident-m2:/root/.m2 \
    -w /ws "$MVN_IMAGE" \
    mvn -B -ntp verify
done

echo "==> [3/5] 构建运行镜像"
for svc in $SERVICES; do
  echo "--> $svc"
  docker build -t "resident-services/${svc}:local" "services/${svc}"
done

echo "==> [4/5] 启动全栈"
docker compose up -d

echo "==> [5/5] 容器状态"
docker compose ps
