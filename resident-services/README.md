# resident-services

社区微服务工程：围绕一条完整业务主线 —— **报修 → 自动生成账单 → 缴费 → 到账通知**（Step 0 登录 + Step 1–16），演示同步调用（OpenFeign + Nacos）与异步领域事件（RabbitMQ）、统一网关鉴权、独立数据库、限流熔断和可观测性。

## 技术栈与依赖版本

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| Java | 25 | 构建 `maven:3.9.16-eclipse-temurin-25`，运行 `eclipse-temurin:25.0.4.1_1-jre` |
| Spring Boot | 4.0.8 | `spring-boot-starter-parent` |
| Spring Cloud | 2025.1.0 | Gateway、OpenFeign、LoadBalancer |
| Spring Cloud Alibaba | 2025.1.0.0 | Nacos Discovery / Config |
| Resilience4j | 见各服务 `pom.xml` | circuitbreaker、ratelimiter、micrometer |
| MySQL | 8.4.11 | 5 个独立数据库 |
| Nacos | v3.2.4 | 注册中心 + 配置中心 |
| RabbitMQ | 4.3.6-management | 领域事件、死信队列 |
| Zipkin | 3.4 | 链路追踪，全量采样 |
| Prometheus | v2.55.1 | 每 10s 抓取 `/actuator/prometheus` |
| Grafana | 11.3.0 | 预置 `resident-services-overview` 大盘 |

## 系统架构与容器清单

共 **16 个容器**：6 个业务服务 + 5 个独立 MySQL + Nacos / RabbitMQ / Zipkin / Prometheus / Grafana。

### 业务服务

| 服务名（Nacos） | 模块 | 容器端口 | 宿主机端口 | 数据库（宿主机端口） |
| --- | --- | --- | --- | --- |
| `gateway-service` | `services/gateway-service` | 8080 | **8080（统一入口）** | — |
| `auth-service` | `services/auth-service` | 8084 | 不映射（仅内网） | `auth_db`（3314） |
| `resident-service` | `services/resident-service` | 8081 | 不映射（仅内网） | `resident_db`（3311） |
| `repair-service` | `services/repair-service` | 8082 | 8092（调试/探针） | `repair_db`（3312） |
| `notice-service` | `services/notice-service` | 8083 | 8093（调试） | `notice_db`（3313） |
| `payment-service` | `services/payment-service` | 8085 | 8095（调试/探针） | `payment_db`（3315） |

- 对外统一入口是 `http://localhost:8080`，浏览器只访问 Gateway；Gateway 用 `lb://服务名` 经 Nacos 发现并转发。
- `resident-service` 不映射宿主机端口，只被 `repair-service` / `payment-service` 通过 OpenFeign + Nacos 内部调用，支持 `--scale` 多实例而不冲突。
- 分组固定为 `PERSONAL_GROUP`。

### 中间件与可观测性

| 容器 | 端口（宿主机） | 说明 |
| --- | --- | --- |
| `nacos` | 18081 控制台 / 18848 / 19848 | 注册中心 + 配置中心，控制台 <http://localhost:18081> |
| `rabbitmq` | 5672 / **15672** | 管理界面 <http://localhost:15672>，账号见 `.env` |
| `zipkin` | 9411 | 链路追踪 UI <http://localhost:9411> |
| `prometheus` | 9090 | 指标 <http://localhost:9090> |
| `grafana` | 3000 | 大盘 <http://localhost:3000>，账号 `admin / admin`（可用 `.env` 的 `GRAFANA_ADMIN_PASSWORD` 覆盖） |

### 五个独立数据库

| 容器 | 库名 | 宿主机端口 | 主要表 |
| --- | --- | --- | --- |
| `resident-db` | `resident_db` | 3311 | `residents` |
| `repair-db` | `repair_db` | 3312 | `repair_tickets` |
| `notice-db` | `notice_db` | 3313 | `notices`、`ticket_notifications`、`payment_notifications` |
| `auth-db` | `auth_db` | 3314 | 认证用户表（启动时写入演示账号） |
| `payment-db` | `payment_db` | 3315 | `bills`、`payment_records` |

表结构由 JPA `ddl-auto: update` 按 Entity 自动生成 / 更新。

## 目录结构

```text
resident-services/
├── compose.yaml                 # 16 个容器编排（业务服务 + 5 DB + Nacos/RabbitMQ/可观测性）
├── .env / .env.example          # 本机凭据（.env 不入库）
├── config/
│   ├── nacos/{dev,test}/        # Nacos 各服务 Data ID 配置
│   ├── prometheus/prometheus.yml
│   └── grafana/                 # 数据源与大盘 provisioning
├── services/
│   ├── gateway-service/         # 统一入口：路由（order 优先级）+ JwtAuthFilter
│   ├── auth-service/            # 登录签发 JWT、BCrypt 密码、演示账号初始化
│   ├── resident-service/        # 业主档案
│   ├── repair-service/          # 报修工单：Feign 校验业主、限流熔断、发报修事件
│   ├── payment-service/         # 账单/缴费：消费报修事件建账单、缴费双表事务、发缴费事件
│   └── notice-service/          # 公告 + 通知：消费报修/缴费事件幂等落库
├── scripts/                     # 冒烟、鉴权、消息、配置、扩缩容、可观测性、端到端脚本
├── docs/                        # 设计文档与答辩材料（PPT、截图、控制台、复习资料）
└── monolith/                    # 早期单体演进对照
```

每个业务服务内部是标准四层：

- `controller/`：接请求、参数校验、返回状态码
- `service/`：业务编排、`@Transactional` 事务、权限校验（`CurrentUser`）
- `repository/`：继承 `JpaRepository` 访问本服务数据库
- `model/`：`@Entity` / `@Table` 映射表
- 另有 `client/`（OpenFeign 客户端）、`messaging/`（RabbitMQ 发布者/监听器）、`config/`（Resilience4j 等）

## 快速开始

### 前置条件

- Docker 与 Docker Compose
- 根目录存在 `.env`（由 `.env.example` 复制，已在 `.gitignore` 中排除）
- 除 Nacos / 数据库密码外，还需 `JWT_SECRET`（Base64，原文 ≥32 字节，Gateway 与 Auth 共享）

### 首次启动

```bash
# 1) 准备本地凭据（PowerShell: Copy-Item .env.example .env）
cp .env.example .env
# 编辑 .env：替换 NACOS_PASSWORD / NACOS_AUTH_TOKEN / JWT_SECRET
# 生成 JWT_SECRET：openssl rand -base64 32

# 2) 首次或更新 Nacos 配置后，把 config/nacos/dev 发布到 Nacos（需 NACOS_PASSWORD）
export NACOS_PASSWORD="<.env 中的 NACOS_PASSWORD>"
bash scripts/nacos-config-init.sh all

# 3) 构建并启动全部 16 个容器
docker compose up -d --build

# 4) 验证统一入口与容器状态
curl http://localhost:8080/actuator/health
docker compose ps
```

> 注意：`docker compose down` 只停并移除容器；**不要加 `-v`**，否则会删除数据库和 Nacos 数据卷，演示数据与初始化账号都会丢失。

### 日常启停与重建

```bash
docker compose ps                       # 查看 16 个容器状态
docker compose stop payment-service     # 停指定服务
docker compose start payment-service    # 启指定服务
docker compose logs --tail 8 payment-service
docker compose restart notice-service
# 改了代码后：重建并启动单个服务
docker compose up -d --build --force-recreate payment-service
```

## 演示账号与权限

统一入口 `http://localhost:8080`。账号由 `auth-service` 首次启动时写入 `auth_db`，密码 BCrypt 存储。

| 用户名 | 密码 | 角色 | 可访问范围 |
| --- | --- | --- | --- |
| `admin` | `admin123` | `ROLE_ADMIN` | 全部读写、改状态、删除、手动建账单 |
| `resident1` | `resident123` | `ROLE_RESIDENT` | 绑定业主档案 `#1`：可创建工单、缴纳本人账单；只能查看本人信息、工单、账单、流水、通知；替他人报修或管理员写操作返回 **403** |

登录与鉴权：

```bash
# 登录拿 JWT（响应 JSON 中 token 字段）
curl -s -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123"}'

# 携带 Token 访问
curl -H "Authorization: Bearer <token>" http://localhost:8080/api/repair-tickets

# 端到端鉴权验证：未登录 401 / 登录 200 / 居民越权 403 / 管理员写入 201
bash scripts/auth-test.sh
```

### 网关路由与权限规则（先选路、后鉴权）

| 路由 id | order | 匹配条件 | requiredRole |
| --- | --- | --- | --- |
| `auth-route` | 默认 | `Path=/api/auth/**` | `permitAll` |
| `repair-create` | 0 | `POST /api/repair-tickets` | `ROLE_ADMIN, ROLE_RESIDENT` |
| `repair-admin-write` | 1 | `PATCH/DELETE /api/repair-tickets/**` | `ROLE_ADMIN` |
| `repair-route` | 10 | `Path=/api/repair-tickets/**` | 登录即可 |
| `payment-pay` | 0 | `POST /api/payments/bills/*/pay` | `ROLE_ADMIN, ROLE_RESIDENT` |
| `payment-admin-write` | 1 | `POST/PATCH/DELETE /api/payments/**` | `ROLE_ADMIN` |
| `payment-route` | 10 | `Path=/api/payments/**` | 登录即可 |
| `resident-admin-write` / `notice-admin-write` | 0 | 对应资源写操作 | `ROLE_ADMIN` |
| `resident-route` / `notice-route` / `notification-route` | 10 | 对应资源读 | 登录即可 |

- `JwtAuthFilter` 先验签，再按命中路由的 `requiredRole` 校验角色，删除客户端伪造的 `X-Username / X-Roles / X-Resident-Id / X-Gateway-Sign` 后注入可信值。
- 服务内 `CurrentUser` 再次兜底：居民只能操作/查看本人数据，越权抛 `ForbiddenException` → **403**。

## 16 步主线数据流

| Step | 内容 | 关键位置 |
| --- | --- | --- |
| 0 | 管理员登录，签发 JWT | `auth-service` `/api/auth/login` |
| 1 | 浏览器发 `POST /api/repair-tickets` | 带 `Authorization: Bearer <token>` |
| 2 | 网关选路 `repair-create`（order 0） | `gateway-service/application.yaml` |
| 3 | `JwtAuthFilter` 验签、校验角色、注入身份头 | `JwtAuthFilter.java` |
| 4 | 报修 Controller 接参数并校验 | `RepairTicketController.java` |
| 5 | Service 编排：身份 → 限流 → Feign → 配额 → 金额 → 落库 → 发事件 | `RepairTicketService.java` |
| 6 | OpenFeign 调 `resident-service` 校验业主存在 | `ResidentClient.java`（外包熔断器 `residentService`） |
| 7 | 写 `repair_db.repair_tickets`（status=OPEN，默认金额 50） | JPA Repository |
| 8 | 发事件到 Topic 交换机 `repair.events`，routingKey `repair.ticket.created` | `RepairEventPublisher.java` |
| 9（并行 A） | payment 消费事件，自动生成账单 `payment_db.bills`（UNPAID），按 `repairTicketId` 幂等 | `RepairTicketCreatedListener` + `PaymentService` |
| 10（并行 B） | notice 消费事件，写 `notice_db.ticket_notifications`，按 `eventId` 幂等 | `TicketNotificationService` |
| 11 | 浏览器发 `POST /api/payments/bills/{id}/pay` | 缴费 |
| 12 | 网关选路 `payment-pay`（order 0） | 管理员 + 居民可进入 |
| 13 | 缴费 Controller 校验支付方式（WECHAT / ALIPAY / CASH） | `PaymentController.java` |
| 14 | Service 同事务：`bills` UNPAID → PAID + 插入 `payment_records` | `PaymentService.java`；居民缴他人账单 403，非 UNPAID 409 |
| 15 | 发事件到 `payment.events`，routingKey `payment.bill.paid` | `PaymentEventPublisher.java` |
| 16 | notice 消费事件，写 `payment_notifications`（按 `eventId` 幂等） | `PaymentNotificationService` |

### 消息拓扑（RabbitMQ）

| 交换机 | 类型 | Routing Key | 队列 | 死信队列 |
| --- | --- | --- | --- | --- |
| `repair.events` | topic | `repair.ticket.created` | `notice.repair-ticket-created.queue` | `notice.repair-ticket-created.dlq` |
| `repair.events` | topic | `repair.ticket.created` | `payment.repair-ticket-created.queue` | `payment.repair-ticket-created.dlq` |
| `payment.events` | topic | `payment.bill.paid` | `notice.bill-paid.queue` | `notice.bill-paid.dlq` |

- 死信交换机：`repair.events.dlx` / `payment.events.dlx`；消费异常抛 `AmqpRejectAndDontRequeueException`，消息不回原队列，进入 DLQ。
- 消息最终一致：报修接口返回 201 时，账单与通知可能稍后才生成；控制台轮询查询即可看到补齐。
- 消费幂等：账单按 `repairTicketId`（数据库唯一约束兜底），通知按 `event_id` 唯一约束去重。

## 限流与熔断（Resilience4j）

`repair-service` 与 `payment-service` 均对 `resident-service` 的 Feign 调用配置了熔断器，创建工单另有每秒 5 次限流（见各服务 `config/ResilienceConfig.java`）：

| 项 | 配置 |
| --- | --- |
| 熔断统计窗口 | `COUNT_BASED`，最近 **10** 次调用 |
| 最少调用次数 | **5** 次（默认 100 大于窗口会导致永不触发，必须显式调小） |
| 失败率阈值 | **≥ 50%** 打开熔断 |
| 打开持续时间 | **10 秒** |
| 半开允许试探 | **3** 次 |
| 不计失败的异常 | `FeignException.NotFound`（业主不存在返回 404，属于正常业务结果） |
| 失败映射 | 下游失败 / 超时 / 熔断打开统一 **503**（不是 500） |
| 创建工单限流 | 每秒 **5** 个令牌，`timeoutDuration=0` 不排队，拿不到立即 **429** |

探针（JSON 含 `circuitBreaker` 与 `rateLimiter` 状态）：

- `GET http://localhost:8092/internal/resilience`（repair-service）
- `GET http://localhost:8095/internal/resilience`（payment-service）

## 配置中心（Nacos Config）

5 个服务通过 `spring.config.import: optional:nacos:<服务名>-<APP_ENV>.yaml?group=PERSONAL_GROUP&refreshEnabled=true` 读取配置，`config/nacos/` 下提供 `dev` 与 `test` 两套：

| 环境 | 主要差异 |
| --- | --- |
| `dev`（默认） | DEBUG 日志、`repair.feature.max-open-tickets-per-resident=2`、Feign 2s/5s |
| `test` | INFO 日志、工单上限 5、Feign 1.5s/3s |

切换环境只需修改 `.env` 的 `APP_ENV` 后重启；修改 Nacos 配置（如工单上限）无需重启即可生效。详细 Data ID 与用途见 [docs/configuration.md](docs/configuration.md)。

## 可观测性

- **Prometheus** <http://localhost:9090>：抓取各服务 `/actuator/prometheus`，指标带 `application` 标签。
- **Grafana** <http://localhost:3000>：预置 `resident-services-overview` 大盘，含熔断状态、限流、请求量、延迟、JVM 等。
- **Zipkin** <http://localhost:9411>：跨服务链路（Gateway → Repair → Resident / Payment → Notice），演示环境全量采样。
- 关键指标：`resilience4j_circuitbreaker_state`、`resilience4j_circuitbreaker_calls`、`resilience4j_ratelimiter_available_permissions`。

## 现场演示命令（原始命令）

> **最简演示方式**（项目根目录 PowerShell / Trae 终端）：`.\scripts\Docker管理.ps1`、`.\scripts\熔断.ps1`、`.\scripts\MQ积压.ps1`、`.\scripts\健康检查.ps1`，或 `.\scripts\演示.ps1` 打开菜单。这些普通 PowerShell 脚本调用 `scripts\demo.ps1`，会自动切回仓库根目录，并把每条真实执行的命令打印出来再执行，内部仍是 `docker compose` / RabbitMQ / MySQL / HTTP 接口。
> Windows PowerShell 原始命令（含登录、熔断、MQ 积压、异常演示）见 `docs/final/现场演示命令-录屏与验收.txt`；以下为 bash / curl 通用版本。

### 1. Docker 管理

```bash
docker compose ps
docker compose ps --format "table {{.Name}}\t{{.Status}}"
docker compose stop payment-service
docker compose ps -a payment-service          # Exited (137)
docker compose start payment-service
docker compose ps payment-service             # Up ... (healthy)
docker compose logs --tail 8 payment-service
```

### 2. 熔断实验

```bash
# 先停下游
docker compose stop resident-service

# 连续 6 次创建报修（间隔 1 秒，避开 5 次/秒限流）→ 全部 HTTP 503
for i in 1 2 3 4 5 6; do
  curl -s -o /dev/null -w "第 $i 次 POST -> HTTP %{http_code}\n" \
    -X POST http://localhost:8080/api/repair-tickets \
    -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
    -d '{"residentId":2,"title":"熔断演示","description":"下游停机","location":"1-301"}'
  sleep 1
done

# 探针：state=OPEN、failureRatePercent=80、notPermittedCalls>=2
curl -s http://localhost:8092/internal/resilience

# 恢复下游 → 等 healthy → 半开 3 次试探 → 再创建 201 → 探针 CLOSED
docker compose start resident-service
docker compose ps resident-service
for i in 1 2 3; do
  curl -s -o /dev/null -w "半开试探 $i -> HTTP %{http_code}\n" \
    -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/repair-tickets?residentId=2"
  sleep 0.5
done
curl -i -X POST http://localhost:8080/api/repair-tickets \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"residentId":2,"title":"熔断恢复-成功","description":"恢复后创建成功","location":"1-301"}'
curl -s http://localhost:8092/internal/resilience
```

### 3. RabbitMQ 积压实验

```bash
# 1) 停消费者（payment-service 仍在运行，另一条分支照常消费）
docker compose stop notice-service

# 2) 查队列：全部为 0
docker compose exec rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged

# 3) 发一条报修（用空闲业主 residentId=2，返回 201）
curl -i -X POST http://localhost:8080/api/repair-tickets \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"residentId":2,"title":"MQ积压演示","description":"先停消费者再发消息","location":"2-201"}'

# 4) 再查队列：notice.repair-ticket-created.queue Ready=1，payment 队列为 0
docker compose exec rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged
# 管理台 http://localhost:15672 → Queues and Streams 刷新，同样可见 Ready=1

# 5) 启动消费者 → 等 healthy → 队列 Ready 回到 0
docker compose start notice-service
docker compose ps notice-service
docker compose exec rabbitmq rabbitmqctl list_queues name messages_ready messages_unacknowledged

# 6) 通知已落库（管理台或接口均可查）
curl -s -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/notifications
```

### 4. 数据库查询

```bash
# 报修工单
docker compose exec repair-db sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" -e "SELECT id,title,status,resident_id,amount FROM repair_tickets ORDER BY id DESC LIMIT 5;"'

# 账单与缴费流水
docker compose exec payment-db sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" -e "SELECT id,repair_ticket_id,resident_id,amount,status FROM bills ORDER BY id DESC LIMIT 5; SELECT id,bill_id,amount,method FROM payment_records ORDER BY id DESC LIMIT 5;"'

# 通知
docker compose exec notice-db sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" -e "SELECT id,ticket_id,resident_id,event_id,title FROM ticket_notifications ORDER BY id DESC LIMIT 5; SELECT id,bill_id,resident_id,event_id,title FROM payment_notifications ORDER BY id DESC LIMIT 5;"'
```

### 5. 多实例扩容

```bash
# resident-service 无宿主机端口，可直接扩到 2 个实例
docker compose up -d --no-recreate --scale resident-service=2 resident-service
# 在 Nacos 控制台 → 服务列表 → PERSONAL_GROUP → resident-service 可见 2 个实例
# 还原为 1 个实例
docker compose up -d --no-recreate --scale resident-service=1 resident-service
```

### 6. 常用异常与状态码演示

| 场景 | 期望结果 | 复现方式 |
| --- | --- | --- |
| 未带 Token | 401 | 不带 `Authorization` 访问 `/api/repair-tickets` |
| 居民替他人报修 | 403 | `resident1` Token，请求体 `residentId` 非 1 |
| 居民执行管理员写操作 | 403 | `resident1` Token `PATCH /api/repair-tickets/{id}/status` |
| 业主不存在 | 404 | 管理员 Token，`residentId=9999` 创建报修 |
| 未完成工单配额已满 | 409 | 同一业主已有 2 张 OPEN/IN_PROGRESS 工单 |
| 重复缴费 | 409 | 对已 PAID 的账单再次 `POST /pay` |
| 创建工单过快 | 429 | 1 秒内连续发超过 5 次创建请求 |
| 下游停机 / 熔断打开 | 503 | 停 `resident-service` 后创建报修 |
| MQ 积压 | Ready > 0 | 停 `notice-service` 后发报修，查队列 Ready=1 |

> 当前本机演示库中 `residentId=1 / 3 / 5` 已各有 2 张未完成工单（此前实验产生的工单 193 / 194 / 195 与通知 23 / 24），现场演示请改用空闲业主（如 `residentId=2`，先查询确认配额），或先清理测试工单。

## 自动化脚本（`scripts/`）

| 脚本 | 作用 |
| --- | --- |
| `nacos-config-init.sh` | 把 `config/nacos/<env>` 发布到 Nacos（`all` 或指定服务） |
| `auth-test.sh` | 鉴权：未登录 401、登录 200、居民越权 403、管理员写入 201 |
| `message-test.sh` | 报修事件 → 通知落库 → 队列/日志校验 |
| `config-test.sh` | Nacos 动态配置刷新验证（工单上限等） |
| `observability-test.sh` | Prometheus / Grafana / Zipkin 与熔断指标验证 |
| `scaling-test.sh` | resident-service 多实例扩容、负载均衡、缩容 |
| `ci-local.sh` | 本地一键检查（编译 + 单测 + 打包 + 镜像构建） |
| `demo.ps1` + `熔断.ps1` 等 | 验收演示脚本与快捷入口（`Docker管理` / `熔断` / `MQ积压` / `健康检查` / `演示` 菜单） |

> 答辩要求：若现场使用脚本封装，先展示脚本内容并解释关键命令，再执行；建议核心演示直接用上面的原始 `docker compose` / `curl` / `rabbitmqctl` 命令。

## 常见问题排查

- **报修返回 409**：该业主 OPEN + IN_PROGRESS 工单已达上限（dev 为 2）。换空闲业主，或在 Nacos 把 `repair-service-dev.yaml` 的 `max-open-tickets-per-resident` 临时改为 3 演示动态刷新。
- **熔断恢复后仍 503**：确认 `resident-service` 已 healthy 且 Nacos 实例恢复；等待 10 秒打开期结束后，用 3 次正常查询完成半开试探。
- **创建返回 429**：每秒限流 5 次，间隔 1 秒再发。
- **登录 401 / 访问 403**：确认 Token 未过期且使用 `Authorization: Bearer <token>`；居民只能操作本人数据。
- **容器启动失败 / 端口占用**：检查 `.env` 必填项；`docker compose ps` 与 `docker compose logs <服务>` 查看原因；确认 8080 / 15672 / 18081 / 3000 / 9090 / 9411 等端口未被其他程序占用。
- **演示数据乱了**：可执行 `docker compose down` 后重新 `up -d`（保留数据卷）；只有明确要重置全部数据时才删除对应数据卷（会清空库）。

## 答辩与演示材料

- PPT：`docs/final/defense-slides-含全链路图片.html`（26 页，含真实终端与管理台截图）
- 真实截图：`docs/final/defense-slides/_shared/screenshots/`
- 可视化控制台：`docs/final/console.html`
- 手机离线复习页：`docs/final/手机复习-微服务答辩.html`；纯文字版：`docs/final/手机复习-纯文字.txt`
- 现场命令清单：`docs/final/现场演示命令-录屏与验收.txt`
- 设计文档：`docs/configuration.md`、`docs/messaging.md`、`docs/security.md`、`docs/service-communication.md`

## AI 工具使用说明

- **使用范围**：代码脚手架与重构建议、文档 / PPT / 复习材料排版整理、测试与演示命令草稿。
- **人工核对与验证**：全部业务代码逐文件核对；16 步主线、权限隔离、限流熔断、MQ 积压等实验均在本机真实执行，终端与管理台截图均为真实截取，不是 AI 生成的结果。
- **可解释、可修改、可现场验证**：关键实现（网关选路与鉴权、报修 Service 编排、Feign 熔断、缴费双表事务、消费幂等与死信）均可在源码中定位，现场可修改参数或停启服务复现。
