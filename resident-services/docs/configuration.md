# 配置中心与多环境配置

## 1. 设计原则

| 配置类型 | 存放位置 | 原因 |
| --- | --- | --- |
| 数据库密码、JWT 签名密钥、Nacos 密码 | 根目录 `.env` → 容器环境变量 | 敏感，禁止入库、禁止进配置中心 |
| 日志级别、Feign 超时、JWT 过期时间、报修业务参数 | Nacos Config | 非敏感，需要集中管理与动态调整 |
| 数据库 URL 结构、服务端口、服务名 | 本地 `application.yaml` | 启动必需，与环境强绑定 |

服务本地 `application.yaml` 只保留「能启动」的最小配置，其余通过 `spring.config.import` 从 Nacos 拉取。

## 2. 环境切换

通过容器环境变量 `APP_ENV` 控制：

- `APP_ENV=dev` → 各服务读取 `<服务名>-dev.yaml`
- `APP_ENV=test` → 各服务读取 `<服务名>-test.yaml`

一套 `compose.yaml`，切换环境只需改 `.env` 里的 `APP_ENV` 后重新 `docker compose up -d`。

每个服务 `application.yaml` 中的加载语句：

```yaml
spring:
  config:
    import: "optional:nacos:<服务名>-${APP_ENV:dev}.yaml?group=${NACOS_GROUP:PERSONAL_GROUP}&refreshEnabled=true"
```

`optional:` 前缀保证 Nacos 不可用时服务仍能启动，便于离线本地开发。

## 3. Data ID 清单

- Namespace：`public`
- Group：`PERSONAL_GROUP`
- 格式：`yaml`

| Data ID | 用途 | 主要内容 |
| --- | --- | --- |
| `resident-service-dev.yaml` | 业主服务 / 开发 | 日志级别 DEBUG |
| `resident-service-test.yaml` | 业主服务 / 测试 | 日志级别 INFO |
| `repair-service-dev.yaml` | 报修服务 / 开发 | 工单上限 2、Feign 2s/5s、DEBUG |
| `repair-service-test.yaml` | 报修服务 / 测试 | 工单上限 5、Feign 1.5s/3s、INFO |
| `notice-service-dev.yaml` | 公告服务 / 开发 | 日志级别 DEBUG |
| `notice-service-test.yaml` | 公告服务 / 测试 | 日志级别 INFO |
| `gateway-service-dev.yaml` | 网关 / 开发 | 网关日志 DEBUG |
| `gateway-service-test.yaml` | 网关 / 测试 | 网关日志 INFO |
| `auth-service-dev.yaml` | 认证服务 / 开发 | JWT 过期 120 分钟、DEBUG |
| `auth-service-test.yaml` | 认证服务 / 测试 | JWT 过期 30 分钟、INFO |

源文件按环境存放在 `config/nacos/<env>/<服务名>.yaml`，由初始化脚本发布到 Nacos。配置即代码，可版本控制、可复现。

## 4. 环境差异

| 配置项 | dev | test | 目的 |
| --- | --- | --- | --- |
| `repair.feature.max-open-tickets-per-resident` | 2 | 5 | dev 收紧便于验证拦截，test 放宽便于连续造数 |
| `logging.level.com.zjgsu.hwy.*` | DEBUG | INFO | dev 便于排查，test 降低噪音 |
| `spring.cloud.openfeign.client.config.default.read-timeout` | 5000 | 3000 | test 快速失败 |
| `auth.jwt.expiration-minutes` | 120 | 30 | test 缩短 Token 生命周期 |

## 5. 动态刷新

`RepairFeatureProperties` 标注 `@ConfigurationProperties("repair.feature")` + `@RefreshScope`。Nacos 配置变更后触发 `EnvironmentChangeEvent`，代理 Bean 重建并重新绑定属性，**无需重启、无需重新打包**。

可观察接口：

```text
GET /api/repair-tickets/config/feature
→ {"maxOpenTicketsPerResident": 2}
```

## 6. 运行命令

```bash
# 1) 发布配置（先准备 .env）
export NACOS_PASSWORD="..."
bash scripts/nacos-config-init.sh all

# 2) 启动
docker compose up -d --build

# 3) 动态配置验证
bash scripts/config-test.sh
```

## 7. 安全

- `.env` 写入 `.gitignore`，仓库只提交 `.env.example` 占位值。
- Nacos 配置内容只含非敏感项；JWT 密钥仍只来自 `JWT_SECRET` 环境变量。
- 演示账号密码可通过 `AUTH_ADMIN_PASSWORD` / `AUTH_RESIDENT_PASSWORD` 覆盖，生产必须修改。
- Nacos 已开启鉴权，脚本通过 `POST /nacos/v3/auth/user/login` 获取临时 accessToken，令牌不落盘。
- Nacos 3.2.4 移除了 v1 配置 API，本方案使用 v3 接口：
  - 登录：`POST /nacos/v3/auth/user/login`
  - 发布：`POST /nacos/v3/admin/cs/config`
  - 读取：`GET /nacos/v3/client/cs/config`
