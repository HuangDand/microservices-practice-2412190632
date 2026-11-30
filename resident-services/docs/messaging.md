# 领域事件与消息设计（RabbitMQ）

## 1. 场景选择

**报修工单创建成功 → 异步生成站内通知。**

业主提交报修后，通知动作（写入通知记录、后续可扩展短信/推送）不需要阻塞创建请求，也不应该因为通知失败导致工单创建失败。因此把「工单已创建」建模为领域事件，由 `repair-service` 发布、`notice-service` 异步消费。

选择该场景的原因：

- 报修与通知是两个不同的业务边界，同步调用会让 `repair-service` 依赖 `notice-service` 的可用性。
- 通知允许延迟，适合异步处理。
- 消费结果可以落库并通过接口查询，便于观察和验证。

## 2. 事件定义

| 项目 | 值 |
| --- | --- |
| 事件名称 | `RepairTicketCreated`（报修工单创建） |
| 生产者服务 | `repair-service` |
| 消费者服务 | `notice-service` |
| Exchange | `repair.events`（topic，durable） |
| Routing Key | `repair.ticket.created` |
| 业务队列 | `notice.repair-ticket-created.queue`（durable） |
| 死信交换机 | `repair.events.dlx`（topic，durable） |
| 死信队列 | `notice.repair-ticket-created.dlq`（durable） |
| 死信 Routing Key | `repair.ticket.created.dlq` |

生产者与消费者都会声明同一套拓扑，消费者尚未启动时消息仍会堆积在队列中，不会丢失。

## 3. 消息 JSON 示例

发送到 `repair.events`、routing key 为 `repair.ticket.created` 的消息体：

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

字段说明：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `eventId` | string | 事件唯一标识（UUID），消费者据此做幂等 |
| `ticketId` | number | 报修工单 ID |
| `residentId` | number | 业主 ID |
| `title` | string | 工单标题 |
| `location` | string | 报修位置 |
| `status` | string | 创建时状态，固定为 `OPEN` |
| `occurredAt` | string | 事件发生时间（ISO-8601），避免跨服务时间类型差异 |

消息头：

```text
content_type: application/json
__TypeId__:   com.zjgsu.hwy.repair.event.RepairTicketCreatedEvent
```

## 4. 处理流程

```text
POST /api/repair-tickets
        │
        ▼
repair-service 保存工单 → RepairEventPublisher
        │  exchange=repair.events  routingKey=repair.ticket.created
        ▼
notice.repair-ticket-created.queue
        │
        ▼
notice-service RepairTicketCreatedListener → ticket_notifications 落库
        │
        ▼
GET /api/notifications 可见异步结果
```

## 5. 可靠性设计

| 环节 | 措施 |
| --- | --- |
| 消息持久化 | Exchange、Queue 均为 `durable`，消息默认持久化 |
| 发布失败 | 发送异常被捕获并记录 `ERROR` 日志（含 `ticketId`），不阻断工单创建；可依据日志人工补偿 |
| 消费幂等 | `ticket_notifications.event_id` 唯一约束；相同 `eventId` 重复投递只落库一次 |
| 消费失败 | 监听器捕获异常记录 `ERROR` 日志，并抛出 `AmqpRejectAndDontRequeueException` |
| 不无限重投 | `spring.rabbitmq.listener.simple.default-requeue-rejected=false`，失败消息不重回原队列 |
| 死信兜底 | 失败消息经 `repair.events.dlx` 进入 `notice.repair-ticket-created.dlq`，可在管理界面查看并人工重放 |

## 6. 运行与验证

```bash
# 1) 启动（首次会拉取 rabbitmq:4.3.6-management 镜像）
docker compose up -d --build

# 2) 管理界面
#    http://localhost:15672  用户名/密码见 .env 中 RABBITMQ_USERNAME / RABBITMQ_PASSWORD
#    Queues 页可看到 notice.repair-ticket-created.queue 与 .dlq

# 3) 端到端验证：创建工单 → 等待异步通知 → 校验队列与日志
bash scripts/message-test.sh
```

管理 API 直接查看队列：

```bash
curl -u "$RABBITMQ_USERNAME:$RABBITMQ_PASSWORD" \
  http://localhost:15672/api/queues/%2F/notice.repair-ticket-created.queue
```

## 7. 可观察证据

- RabbitMQ 管理界面：业务队列与死信队列、消息进出计数。
- `repair-service` 日志：`[Event] 发送工单创建事件 eventId=... ticketId=...`
- `notice-service` 日志：`[Notify] 收到工单创建事件 ...`、`[Notify] 通知已生成 id=...`
- 业务接口：`GET /api/notifications` 返回由事件异步生成的通知记录。
