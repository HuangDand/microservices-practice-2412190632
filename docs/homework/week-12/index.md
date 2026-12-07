# Week 12 · 多实例扩容与网关转发验证

本周把 `resident-service` 从 1 个实例扩容到 2 个实例，验证网关分发、实例共用业务数据、停掉原实例后仍可读写、以及缩容后数据一致。全程通过现有网关访问业务接口。

## 1. 扩容方案

### 扩容对象

| 项目 | 值 |
| --- | --- |
| 服务名 | `resident-service` |
| 职责 | 业主档案管理（新增、查询、修改、删除） |
| 数据库 | `resident_db`（MySQL 容器 `resident-db`，宿主机 3311） |
| 技术栈 | Spring Boot + Spring Data JPA + Nacos Discovery |
| 请求入口 | `http://localhost:8080/api/residents`（API Gateway 统一入口） |
| 网关路由 | `lb://resident-service`（基于 Nacos 注册发现，不固定实例地址） |

用于验证的读写接口：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/api/residents` | 新增业主，需管理员 Token |
| `GET` | `/api/residents/{id}` | 查询业主详情，需登录 Token，响应头带 `X-Instance-Id` |
| `PATCH` | `/api/residents/{id}` | 修改业主，需管理员 Token |

`GET /api/residents/{id}` 会写入 `X-Instance-Id` 响应头（值为 `容器主机名#进程号`），用它识别本次请求实际由哪个实例处理。

### 三个阶段

| 阶段 | 实例数 | 操作 |
| --- | --- | --- |
| 单实例基线 | 1 | 新建业主记录，保存 ID、关键字段和原容器 ID |
| 双实例运行 | 2 | 重复读取原记录，统计命中的不同实例 |
| 停止原实例 | 1 | 停掉原容器，等待网关刷新后读原记录并新建记录 |
| 恢复并缩容 | 1 | 恢复后缩容，核对两条记录仍在 |

### 组件关系

```text
                    ┌──────────────────────────┐
   HTTP 8080  ────▶ │      gateway-service     │
                    │  route: lb://resident-   │
                    │         service          │
                    └────────────┬─────────────┘
                                 │ 注册发现（Nacos PERSONAL_GROUP）
                 ┌───────────────┴───────────────┐
                 ▼                               ▼
      ┌────────────────────┐         ┌────────────────────┐
      │ resident-service-1 │         │ resident-service-2 │
      │ 8081               │         │ 8081               │
      └─────────┬──────────┘         └─────────┬──────────┘
                │       同一份业务数据          │
                └──────────────┬───────────────┘
                               ▼
                    ┌────────────────────┐
                    │  resident-db       │
                    │  resident_db       │
                    └────────────────────┘
```

### 为什么必须共用同一份数据

业主记录是对外的一致业务实体。如果两个实例各自保存在内存或容器本地文件里，网关把请求分发到哪个实例，用户就看到哪一份数据，会出现“刚创建成功、再查却 404”的现象。因此两个实例必须连接同一个 MySQL 库，实例本身保持无状态。

增加应用实例后：

- 数据库连接数会随实例数线性增长，每个实例都有自己的连接池（默认 HikariCP 最大 10 个连接）。
- 两个实例、每个 10 连接，峰值就是 20 个连接，需要确认 MySQL 的 `max_connections` 足够。
- 应用实例横向扩展解决的是请求并发与单点故障，不解决数据库本身的容量与连接上限。

## 2. 多实例配置

### 现有配置已支持扩容

`compose.yaml` 中 `resident-service` 的关键配置：

```yaml
  resident-service:
    build: ./services/resident-service
    restart: unless-stopped
    # 不映射宿主机端口：只通过网关和 Nacos 服务名访问，
    # --scale 扩容时不会出现宿主机端口冲突
    ports: []
    environment:
      SERVER_PORT: 8081
      SPRING_APPLICATION_NAME: resident-service
      DB_URL: jdbc:mysql://resident-db:3306/resident_db?...
```

满足扩容的三个前提：

1. **没有固定 `container_name`**：Compose 自动生成 `-1`、`-2` 后缀，不会重名。
2. **没有重复映射宿主机端口**：`ports: []`，两个实例都只在容器网络内监听 8081。
3. **没有固定实例 ID**：实例标识由容器主机名和进程号动态生成，两个实例天然不同。

因此本次**不需要修改业务代码**，直接使用 Compose 的 `--scale`。

### 扩容命令

```bash
# 扩容到 2 个实例（--no-recreate 保持已有容器不重建）
docker compose up -d --no-recreate --scale resident-service=2 resident-service

# 查看两个容器
docker compose ps resident-service
```

两个实例以同一个服务名 `resident-service`、同一分组 `PERSONAL_GROUP` 注册到 Nacos，Nacos 中表现为同一个服务下的两条实例记录：

![双实例容器状态](screenshots/01-compose-ps.png)

![Nacos 中同一服务的两个实例](screenshots/02-nacos-instances.png)

### 实例标识

```bash
docker ps --filter name=resident-services-resident-service --format '{{.ID}}  {{.Names}}'
```

两个容器的 hostname 不同，因此 `X-Instance-Id` 也不同。后续验证脚本依靠这个响应头判断请求落在哪个实例。

## 3. 扩容验证

### 验证脚本

```bash
bash scripts/scaling-test.sh
```

脚本自己执行扩缩容与停止/恢复命令，并按阶段校验。也可手动执行命令后再运行脚本检查。

### 阶段一：单实例基线

```bash
docker compose up -d --no-recreate --scale resident-service=1 resident-service
```

新建一条带本次实验标识的业主记录：

```bash
curl -X POST http://localhost:8080/api/residents \
  -H "Authorization: Bearer <admin-token>" \
  -H "Content-Type: application/json" \
  -d '{"fullName":"扩容验证-<时间戳>","phone":"1<时间戳>","building":"扩容楼","unitNumber":"701"}'
```

记录：

- 记录 ID（`id`）
- 关键字段：`fullName`、`phone`
- 原容器 ID（`docker ps --format '{{.ID}}'`）

### 阶段二：双实例

扩容到 2 个实例并等待健康后，脚本**持续轮询读取**同一条原记录，最多等待 120 秒，直到请求命中两个不同实例（Nacos 实例列表与网关负载均衡缓存刷新都需要时间）。脚本统计 `X-Instance-Id` 出现的不同取值：

```text
[PASS] resident-service 双实例健康（副本 2）
[PASS] 双实例下读取原记录成功 24/24 次
[PASS] 请求命中 2 个不同实例（网关经注册发现分发）
      -> 66d72e0db18c#1  命中 12 次
      -> c98c56c2890c#1  命中 12 次
```

只展示两个容器不足以说明请求被分发，这里用响应头证明两个实例都实际处理了网关请求。

![两个实例的请求命中统计](screenshots/03-instance-headers.png)

### 阶段三：停止原实例

```bash
docker stop <原容器ID>
```

Nacos 实例摘除和网关负载均衡缓存刷新都需要时间，脚本每 3 秒重试一次、最多等待 150 秒，以实例就绪后的结果为准：

```text
[PASS] 原实例停止后仍能读取原记录（处理实例 7b1e5d0a2c9f#1）
[PASS] 剩余实例新建记录成功 id=...
[PASS] 剩余实例读回新记录字段一致（处理实例 7b1e5d0a2c9f#1）
```

### 阶段四：恢复并缩容

```bash
docker start <原容器ID>
docker compose up -d --no-recreate --scale resident-service=1 resident-service
```

缩容后网关缓存仍可能指向已删除实例，脚本每 3 秒重试、最多等待 120 秒，再通过网关核对两条记录：

```text
[PASS] 已恢复单实例（副本 1）
[PASS] 原记录仍在：id=... phone=1...
[PASS] 停原实例期间新建的记录仍在：id=...
```

![验证脚本结果](screenshots/04-scaling-test.png)

### 脚本输出汇总

```text
=============================================
  原容器: resident-services-resident-service-1 (a1b2c3d4e5f6)
  原记录: id=128  fullName=扩容验证-1765000000  phone=11765000000
  新增记录: id=129
  PASS=16  FAIL=0
=============================================
```

脚本不清空已有数据，使用时间戳生成唯一手机号，可重复执行；关键检查失败时返回非零退出码。

## 4. 复盘说明

### 什么证据证明新增实例能读取扩容前的数据

- 原记录在单实例阶段创建，记录了 `id` 和 `phone`。
- 扩容到两个实例后，20 次以上轮询读取全部返回 `200`，且 `fullName`、`phone` 与原记录一致。
- 响应头 `X-Instance-Id` 出现两个不同取值，说明两个实例都读到了同一条数据库记录，而不是各自内存里的副本。

### 为什么停止一个实例后仍可继续服务

需要同时满足：

1. 至少还有一个健康实例在运行，并且健康检查通过。
2. 该实例已在 Nacos 注册，网关能通过注册发现拿到可用实例列表。
3. 业务数据在共享数据库里，新实例不依赖旧实例的本地状态。

停止原实例后，Nacos 会因心跳超时摘除该实例，网关的负载均衡缓存刷新后只向剩余实例转发。等待期间可能出现少量失败，所以脚本采用重试而不是要求零中断。

### 如果数据库成为瓶颈或不可用，仅增加应用实例能否解决

不能。应用实例只分担请求处理，所有实例仍访问同一个数据库：

- 数据库连接数、CPU、IO 会随实例数增加而成为瓶颈。
- 数据库不可用时，实例再多也无法完成读写。
- 这种情况需要读写分离、分库分表、缓存或提升数据库规格，而不是继续加应用实例。

### 本次发现的配置与刷新现象

- `resident-service` 不映射宿主机端口，因此 `--scale` 不会出现端口冲突；如果映射了固定端口，第二个实例会启动失败。
- 停止实例后业务恢复不是立即完成：Nacos 实例摘除和 Spring Cloud LoadBalancer 缓存都有延迟，验证时需要设置重试上限。
- 缩容后不能假设保留的是哪一个容器，数据一致性只能通过共享数据库保证，不能依赖某个具体容器还活着。
