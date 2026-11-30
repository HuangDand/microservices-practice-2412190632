# Week 10 · Nacos Config 配置中心

## 1. 配置中心

### 实现思路

- 5 个服务（resident / repair / notice / gateway / auth）全部接入 `spring-cloud-starter-alibaba-nacos-config`。
- 使用 Spring Boot 3+ 的 `spring.config.import` 导入，不再使用 `bootstrap.yml`。
- 迁移的非敏感配置：日志级别、Feign 超时、JWT 过期时间、报修业务参数。
- 导入语句带 `optional:` 前缀，Nacos 不可用时服务仍可启动。
- 配置源文件放在 `config/nacos/<env>/`，由脚本发布，保证可复现。

### 运行命令

```bash
export NACOS_PASSWORD="nacos-dev-2026"
bash scripts/nacos-config-init.sh all
docker compose up -d --build
```

### 结果

- `nacos-config-init.sh` 输出 10 条 `[PASS]`，Data ID 全部发布成功。
- Nacos 控制台「配置管理」可见 10 条配置，Group 均为 `PERSONAL_GROUP`。
- 服务启动日志出现 `Located property source: [NacosPropertySource ...]`。

截图：`screenshots/01-nacos-config-list.png`

## 2. 多环境配置

### 实现思路

- 用容器环境变量 `APP_ENV` 决定读取哪个 Data ID，一套 compose 支持两个环境。
- dev 与 test 在业务参数、日志级别、Feign 超时、JWT 有效期上都有明确差异。
- 完整 Data ID、Group、用途见 [docs/configuration.md](../../configuration.md)。

### 运行命令

```bash
# dev
APP_ENV=dev docker compose up -d

# test
APP_ENV=test docker compose up -d
```

### 结果

| 环境 | 工单上限 | 日志级别 | Feign read-timeout | JWT 有效期 |
| --- | --- | --- | --- | --- |
| dev | 2 | DEBUG | 5000 ms | 120 分钟 |
| test | 5 | INFO | 3000 ms | 30 分钟 |

`GET /api/repair-tickets/config/feature` 在两个环境下返回不同的 `maxOpenTicketsPerResident`。

截图：`screenshots/02-env-diff.png`

## 3. 动态配置验证

### 实现思路

选取可观察的业务参数 `repair.feature.max-open-tickets-per-resident`：

1. 读取当前上限。
2. 连续创建到超限，验证被 409 拦截。
3. 通过 Nacos v3 API 修改上限。
4. 轮询服务接口直到读到新值。
5. 再创建工单，验证放行。

整个过程**不重启容器、不重新打包**。

### 运行命令

```bash
export NACOS_PASSWORD="nacos-dev-2026"
bash scripts/config-test.sh
```

### 结果

```text
[PASS] 前 2 个工单全部创建成功
[PASS] 超出上限被拒绝 (HTTP 409)
[PASS] 配置热更新生效：上限 2 -> 4（未重启）
[PASS] 放宽上限后同一业主可继续创建 (HTTP 201)
[PASS] 配置已恢复为 2
```

截图：`screenshots/03-config-change.png`、`screenshots/04-config-test.png`

## 4. 安全配置

### 实现思路

- `.env` 被 `.gitignore` 排除，仓库只提交 `.env.example`。
- Nacos 中的配置不含任何密码或签名密钥。
- JWT 密钥只来自 `JWT_SECRET` 环境变量。
- 演示账号密码支持 `AUTH_ADMIN_PASSWORD` / `AUTH_RESIDENT_PASSWORD` 覆盖。

### 运行命令

```bash
cp .env.example .env
# 修改 NACOS_PASSWORD、JWT_SECRET 等占位值
```

### 结果

- `git status` 不含 `.env`。
- `.env.example` 全部为占位值。
- README「测试账号与角色」列出可用账号。

截图：`screenshots/05-env-example.png`
