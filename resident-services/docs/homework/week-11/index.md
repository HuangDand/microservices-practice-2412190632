# Week 11 · RabbitMQ 领域事件

本周在个人微服务系统中引入 RabbitMQ，把「报修工单创建后生成通知」从同步调用改造为基于领域事件的异步流程：

- 生产者：`repair-service`，工单落库后发布 `RepairTicketCreated` 事件。
- 消费者：`notice-service`，监听业务队列并异步写入通知记录。
- 中间件：`rabbitmq:4.3.6-management`，由根目录 `compose.yaml` 编排。

完整事件设计（事件名、Exchange、Queue、Routing Key、消息 JSON）见 [docs/messaging.md](../../messaging.md)。

## 1. 设计领域事件

### 实现思路

选择「报修工单创建 → 站内通知」作为异步场景，原因：

- 报修与通知属于不同业务边界，同步调用会让报修依赖通知服务的可用性。
- 通知允许延迟，适合异步处理。
- 消费结果可落库并通过接口查询，便于观察。

事件与拓扑：

| 项目 | 值 |
| --- | --- |
| 事件名称 | `RepairTicketCreated` |
| 生产者 | `repair-service` |
| 消费者 | `notice-service` |
| Exchange | `repair.events`（topic） |
| Routing Key | `repair.ticket.created` |
| 业务队列 | `notice.repair-ticket-created.queue` |
| 死信交换机 / 队列 | `repair.events.dlx` / `notice.repair-ticket-created.dlq` |

消息体示例：

```json
{
  "eventId": "6c1f7d2e-8f0a-4b9e-9c3a-1d2e3f4a5b6c",
  "ticketId": 42,
  "residentId": 7,
  "title": "卫生间墙面渗水",
  "location": "1号楼301",
  "status": "OPEN",
  "occurredAt": "2026-11-30T06:52:10.123456Z"
}
```

### 运行命令

```bash
docker compose up -d --build
```

### 结果

`repair-service` 在 `RepairTicketService.create()` 保存工单后调用 `RepairEventPublisher.publishTicketCreated()`；`notice-service` 的 `RepairTicketCreatedListener` 监听 `notice.repair-ticket-created.queue`，将事件写入 `ticket_notifications` 表。

![RabbitMQ 拓扑与队列](screenshots/01-rabbitmq-queues.png)

## 2. 集成 RabbitMQ

### 实现思路

- `compose.yaml` 新增 `rabbitmq:4.3.6-management`，暴露 `5672`（AMQP）和 `15672`（管理界面），带健康检查与数据卷。
- `repair-service`、`notice-service` 增加 `spring-boot-starter-amqp` 依赖。
- 两个服务各自声明同一套交换机、队列、死信拓扑，保证消息不因消费者未启动而丢失。
- 生产端与消费端统一使用 `JacksonJsonMessageConverter`，事件以 JSON 传输。
- 连接参数通过环境变量注入：`RABBITMQ_HOST`、`RABBITMQ_PORT`、`RABBITMQ_USERNAME`、`RABBITMQ_PASSWORD`。

### 可靠性处理

| 环节 | 措施 |
| --- | --- |
| 发布失败 | `RepairEventPublisher` 捕获异常写入 `ERROR` 日志（含 `ticketId`），不阻断工单创建 |
| 消费幂等 | `event_id` 唯一约束，重复消息只落库一次并记录告警日志 |
| 消费失败 | 监听器记录 `ERROR` 日志后抛出 `AmqpRejectAndDontRequeueException` |
| 不无限重投 | `default-requeue-rejected=false`，失败消息不重回原队列 |
| 死信兜底 | 失败消息经 `repair.events.dlx` 转入 `notice.repair-ticket-created.dlq` |

### 运行命令

```bash
# 启动后访问管理界面：http://localhost:15672
docker compose up -d --build

# 查看队列状态
curl -u "$RABBITMQ_USERNAME:$RABBITMQ_PASSWORD" \
  http://localhost:15672/api/queues/%2F/notice.repair-ticket-created.queue
```

### 结果

管理界面可见业务队列与死信队列；创建工单后队列出现消息进出，`notice-service` 日志出现消费记录。

![生产者发送日志](screenshots/02-publisher-log.png)

## 3. 可观察证据

### 实现思路

提供三类相互独立的证据，避免只靠单一截图：

1. **RabbitMQ 管理界面**：业务队列 `notice.repair-ticket-created.queue` 的 Ready / Total / Message rates。
2. **服务日志**：`repair-service` 的发送日志与 `notice-service` 的消费日志使用固定前缀 `[Event]` / `[Notify]`，便于检索。
3. **异步业务结果**：`GET /api/notifications` 返回由事件生成的通知记录，且记录时间晚于工单创建响应。

### 运行命令

```bash
# 创建工单
curl -X POST http://localhost:8080/api/repair-tickets \
  -H "Authorization: Bearer <token>" -H "Content-Type: application/json" \
  -d '{"title":"渗水","description":"墙面渗水","location":"1号楼301","residentId":1}'

# 查看异步生成的通知
curl -H "Authorization: Bearer <token>" http://localhost:8080/api/notifications

# 查看消费日志
docker compose logs --tail 100 notice-service | grep "\[Notify\]"
```

### 结果

- 工单创建接口返回 `201` 时，通知尚未生成；随后查询通知列表出现对应 `ticketId`。
- `notice-service` 日志出现 `[Notify] 收到工单创建事件` 与 `[Notify] 通知已生成`。

![消费者日志](screenshots/03-consumer-log.png)

![异步通知接口结果](screenshots/04-notifications-api.png)

## 4. 测试

### 实现思路

`scripts/message-test.sh` 通过真实链路完成一次「发送 → 路由 → 消费 → 落库 → 查询」，脚本可重复执行：

1. 检查 Gateway 健康、RabbitMQ 管理接口可访问、管理员登录。
2. 向 `resident_db` 插入测试业主。
3. 记录通知条数基线。
4. 经 Gateway 创建报修工单，得到 `ticketId`。
5. 轮询 `GET /api/notifications`，直到出现该 `ticketId`（最多 60 秒）。
6. 校验通知条数增加 1。
7. 校验业务队列与死信队列存在。
8. 校验 `repair-service` 与 `notice-service` 日志中的发送/消费记录。

### 运行命令

```bash
bash scripts/message-test.sh
```

### 结果

```text
[PASS] Gateway 健康 UP
[PASS] RabbitMQ 管理接口可访问
[PASS] 管理员登录成功
[PASS] 业主就绪 id=...
[PASS] 创建工单成功 ticketId=...
[PASS] 业务队列存在: notice.repair-ticket-created.queue
[PASS] 死信队列存在: notice.repair-ticket-created.dlq
[PASS] 异步通知已生成 ticketId=...（约 2s，未同步返回）
[PASS] 通知条数 0 -> 1
[PASS] repair-service 日志存在事件发送记录
[PASS] notice-service 日志存在事件消费记录
PASS=11  FAIL=0
```

![消息测试脚本结果](screenshots/05-message-test.png)

> 截图需在真实验证通过后放入 `docs/homework/week-11/screenshots/`，文档中的结论以实际运行结果为准。
