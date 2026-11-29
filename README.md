# 企业 IT 服务工单平台（含 AI 分派）

员工提交 IT 工单（比如 VPN 连不上、账号锁定、电脑蓝屏），系统用大模型判断分类、优先级并推荐处理坐席，坐席在网页工作台实时看到新单并领取处理。超过 SLA 时限还没解决的工单会自动升级。

这个项目的重点不在 CRUD，而在工单系统里真实会遇到的几类后端问题：**重复提交、多人抢同一张单、缓存和数据库不一致、异步消息丢失或重复、超时任务、大模型输出不可控**。每一类都有对应的实现和能跑的测试，文中标“实测”的数字都来自测试输出。

## 技术栈

| 层 | 选型 |
| --- | --- |
| 后端 | Java 17、Spring Boot 3.4、Spring Security + JWT、MyBatis-Plus、Spring AOP |
| 存储 | MySQL 8、Redis 7（缓存 / 幂等 / 限流 / Pub/Sub）、Redisson（分布式锁） |
| 消息 | RabbitMQ（Topic 交换机、重试队列、TTL + 死信队列） |
| AI | Spring AI 1.0（OpenAI 兼容协议，默认通义千问 qwen-plus）、JSON Schema 校验 |
| 前端 | Vue 3 + TypeScript + Element Plus + Pinia、EventSource（SSE） |
| 部署 | Docker 多阶段构建、Nginx 反向代理、Docker Compose |
| 测试 | JUnit 5、Testcontainers（真实 MySQL / Redis / RabbitMQ 容器）、Awaitility |

## 架构

```
 浏览器 (Vue3)
   │  HTTP /api/*             SSE /api/sse/subscribe
   ▼                           ▲
 Nginx ── SSE 路径关闭缓冲 ────┘
   │
   ▼
 Spring Boot
   │ JWT 过滤器 → @PreAuthorize 角色校验 → Lua 滑动窗口限流
   │ 提交：requestId 幂等 → 写库（事务）
   │        └─ 事务提交后（AFTER_COMMIT）发 MQ 消息
   │ 抢单：Redisson 锁 + version 乐观锁
   │ 详情：Redis 旁路缓存，写库后删缓存 + 延迟双删
   │
   ├──► RabbitMQ  ticket.topic
   │      ├─ ticket.created.ai      → AI 分类消费者 → 大模型 / 规则兜底
   │      ├─ ticket.created.notify  → 通知消费者
   │      ├─ xxx.retry（TTL 到期死信回主队列），超过 3 次进 ticket.parking
   │      └─ ticket.sla.delay.P1~P4（TTL）→ 死信 → ticket.sla.expired → 自动升级
   │
   └──► Redis Pub/Sub ──► 每个实例的 SseHub ──► 推给自己持有连接的在线用户
```

### 工单状态机

```
NEW ──领取/指派──▶ ASSIGNED ──▶ IN_PROGRESS ──▶ RESOLVED ──▶ CLOSED
 │                   │                ▲             │
 └──────▶ CANCELLED ◀┘                └── REOPENED ◀┘
```

合法流转集中定义在 `TicketStatus`，每次变更都经过 `TicketStateMachine` 校验“能不能从当前状态到目标状态、这个人有没有资格操作”。落库用 `UPDATE ... WHERE id=? AND status=?` 做 CAS，两个请求同时改状态时只有一个成功。

## 快速开始

### 方式一：Docker Compose 一键启动

```bash
# 可选：配置大模型 Key。不配也能跑，分类会自动走关键词规则
export LLM_API_KEY=你的百炼Key

docker compose up -d --build
```

启动后打开 http://localhost:8088 。测试账号的密码都是 `123456`：

| 账号 | 角色 | 说明 |
| --- | --- | --- |
| emp1 / emp2 | 员工 | 只能提交和查看自己的工单 |
| agent_net / agent_acc / agent_hw / agent_sw | 坐席 | 分别负责网络、账号、硬件、软件 |
| admin | 管理员 | 查看全部用户和统计，手动指派 |

RabbitMQ 管理台在 http://localhost:15672 （guest / guest），可以看到重试队列和 SLA 延迟队列里的消息。

### 方式二：本地开发

```bash
docker compose up -d mysql redis rabbitmq   # 只起依赖
cd backend && mvn spring-boot:run           # 后端 8080
cd web && npm install && npm run dev        # 前端 5173，/api 自动代理到 8080
```

### 跑测试

```bash
cd backend && mvn test
```

需要本机有 Docker。测试用 Testcontainers 起真实的 MySQL、Redis、RabbitMQ，不用 H2 或内存假实现，这样并发测试的结果才有意义。当前 18 个测试类、33 个用例全部通过。

可复现的测试和实验条件见[测试记录](docs/test-evidence.md)。记录中列出历史观测、用例入口以及哪些断言可由测试自动核对。

## 核心设计

### 1. 权限与统一规范

- 三种角色：员工、坐席、管理员。JWT 无状态登录，`@PreAuthorize` 做接口级权限。员工查询时在 SQL 条件里强制带上 `creator_id`，不依赖前端传参。
- 统一返回体 `Result<T>` 加 `GlobalExceptionHandler`：业务异常、参数校验失败、无权限（403）、未登录（401）都返回中文提示和固定错误码。
- `@OpLog` 注解加环绕切面记录操作日志，成功和失败都记，失败时记下异常信息和耗时。

### 2. 提交幂等：三层防重

员工网络卡顿时连点提交，或者前端超时重试，都可能产生重复工单。前端每次打开提交表单生成一个 `requestId`，后端分三层拦：

1. **Redis `SET NX EX 60`**：同一个“用户 + requestId”只有第一个请求能拿到，其余直接返回 409，挡住绝大部分重复请求。
2. **数据库唯一索引** `(creator_id, request_id)`：Redis 键过期或 Redis 故障时的最后防线，插入冲突时捕获异常，返回已经存在的那张工单。
3. **MQ 消费端按消息 ID 去重**：防止消息重投导致重复分类、重复通知。

> 实测：10 个线程同时用同一个 requestId 提交，**数据库只入库 1 条**。多次运行中 200 和 409 的比例会变化（例如 200=1、409=9），但入库条数始终是 1。

### 3. 抢单：分布式锁 + 乐观锁

多个坐席同时点“领取”同一张新单，只能有一个人成功。

- 外层用 Redisson 锁 `ticket:claim:{id}`，等待时间 0 秒，拿不到直接提示“已被他人领取”，不让请求排队堆积。
- 内层用 MyBatis-Plus `@Version` 乐观锁：就算锁因为超时提前释放，`UPDATE ... WHERE version=?` 也只会有一个成功。

> 实测：4 个坐席同时领取同一张单，返回码 `[409, 409, 409, 200]`，只有一人领到。

### 4. 缓存一致性：三种顺序的对比实验

工单详情走 Redis 旁路缓存。为了说明为什么选“先写库再删缓存，再加延迟双删”，写了一个对比实验（`CacheConsistencyExperimentTest`）：一个线程更新工单，另一个线程恰好在缓存被删后读到旧值并回填缓存。实验用注入延迟的方式稳定复现这个时间窗口，每种策略跑 500 轮，统计最后缓存和数据库不一致的次数。

> 实测（每种 500 轮）：
>
> | 策略 | 不一致次数 |
> | --- | --- |
> | 先删缓存，再写库 | 459（91.8%） |
> | 先写库，再删缓存 | 267（53.4%） |
> | 先写库，再删缓存，500ms 后再删一次 | 1（0.2%） |

这是**刻意放大竞争窗口**的实验，真实环境里不一致的概率远低于这些数字，实验的意义在于对比三种顺序的相对差异。延迟双删也做不到 100%，剩下的情况靠缓存过期时间兜底。

### 5. 限流

用 Redis + Lua 实现滑动窗口：ZSET 存请求时间戳，一次 Lua 调用里完成清理过期记录、计数、写入，保证原子性。每个员工每分钟最多提交 5 张工单。

> 实测：1 秒内连发 20 次提交，前 5 次返回 200，后 15 次返回 429。

### 6. 异步处理：RabbitMQ

- **事务提交后才发消息**：用 `@TransactionalEventListener(phase = AFTER_COMMIT)`，避免“事务回滚了但消息已经发出去，消费者查不到工单”。同时开启 publisher confirm。
- **失败重试不堵队列**：消费异常时不直接 requeue（会立刻无限重试，卡住整个队列），而是把消息投到对应的 `xxx.retry` 队列。这个队列的 TTL 是 5 秒，到期后通过死信回到主队列。消息头 `x-retry-count` 记录重试次数，超过 3 次就进 `ticket.parking` 停车场，等人工处理。
- **毒消息**：消费者用原始消息监听器，先拿到字节再自己解析。这样格式错误的消息也会走上面的重试和停车场流程，不会在进入业务代码之前就被框架反复退回。
- **补偿任务**：定时扫描 AI 状态长时间停在 PENDING 的工单，重新投递，覆盖“事务提交后、消息发出前进程挂了”和“消息进了停车场”这两种情况。

### 7. SLA 超时自动升级

每个优先级一个延迟队列（P1 30 分钟、P2 2 小时、P3 8 小时、P4 24 小时）。工单创建时投一条消息，TTL 到期后进死信交换机，再路由到 `ticket.sla.expired`。消费者检查工单这时是否还没解决，没解决就把优先级提升一级、升级次数加 1、给管理员发站内通知，并按新优先级重新计时（已经是 P1 的不再续）。

升级用带条件的 `UPDATE ... WHERE sla_deadline = 消息里的截止时间`，重复消息或并发消费只会升级一次。

为什么不把所有消息放进同一个队列、每条单独设 TTL：RabbitMQ 只检查队头消息是否过期，短 TTL 的消息排在长 TTL 后面会被堵住。按优先级拆队列后，同一个队列里的 TTL 都一样，就没有这个问题。

### 8. 大模型分类与分派

- 工单入库后，AI 消费者调用大模型，让它输出分类、优先级、推荐处理人、置信度和理由。
- 输出用 JSON Schema 校验（枚举值、必填字段、置信度范围），不合格的直接丢弃，不会把不合法的值写进库。
- **规则兜底**：没配 Key、调用超时、输出不合格、置信度低于 0.6，都会回退到关键词规则分类，再在对应技能组里选当前未结工单最少的坐席。工单上记录 `ai_source`（LLM 或 RULE），坐席台能看到是哪种方式分的。
- 大模型调用发生在**数据库事务之外**（消息消费阶段），模型响应慢也不会占住数据库连接。
- 分类结果用定向 `UPDATE` 只写 AI 相关字段，没有用 `updateById`，避免把 version 加 1 后和坐席抢单产生冲突。

### 9. SSE 实时推送

- 坐席台通过 EventSource 订阅 `/api/sse/subscribe`。新工单分类完成、工单状态变化都会推过来，前端局部刷新列表。
- 多实例部署时，用户的 SSE 连接可能在任意一个实例上，所以事件先发到 Redis Pub/Sub，每个实例收到后推给自己持有的连接。
- 每 15 秒发一条心跳注释，防止 Nginx 或负载均衡因为连接空闲而断开。Nginx 对 SSE 路径关闭 `proxy_buffering`，后端也返回 `X-Accel-Buffering: no`。
- 停机时先主动关闭所有 SSE 连接（实现 `SmartLifecycle`），否则 Tomcat 优雅停机会一直等长连接，每次发版都多等 30 秒。

## 目录结构

```
backend/src/main/java/com/example/ticket/
├── common/      统一返回体、错误码、全局异常
├── security/    JWT 过滤器、SecurityConfig、当前用户
├── user/        登录、用户、种子数据
├── ticket/      工单 Controller / Service / 状态机 / Mapper
├── oplog/       @OpLog 注解与切面
├── idempotent/  提交幂等
├── cache/       详情缓存与延迟双删
├── ratelimit/   Lua 滑动窗口限流
├── mq/          RabbitMQ 拓扑、可靠消费、事务提交后发消息
├── notify/      通知消费者
├── sla/         SLA 延迟队列与升级
├── ai/          大模型调用、Schema 校验、规则兜底、补偿任务
└── sse/         SSE 连接管理与跨实例广播
web/             Vue3 前端（员工页、坐席台）和 Nginx 配置
```

## 分阶段开发记录

每个提交完成一个子任务，可以用 `git log --reverse` 按顺序看。下面是每一步的要点和踩过的坑。

| 阶段 | 内容 | 学到的东西 |
| --- | --- | --- |
| T1 | 项目骨架、统一返回体、全局异常 | 先把错误返回格式定下来，后面每个接口都省事 |
| T2 | Spring Security + JWT、三种角色 | `@PreAuthorize` 抛出的 `AccessDeniedException` 默认会被全局异常处理器当成 500，需要单独处理成 403 |
| T3 | 提交与分页列表、参数校验 | “员工只能看自己的工单”要在 SQL 条件里强制加，不能相信前端传的参数 |
| T4 | 状态机 | 流转规则集中在一处；落库用 CAS，防止并发改状态 |
| T5 | AOP 操作日志 | 切面记录失败日志后要把原异常继续抛出，不能吞掉 |
| T6 | 三层幂等 | Redis 是第一道快速拦截，唯一索引才是最终保证 |
| T7 | 分布式锁 + 乐观锁 | 锁有过期时间，过期后可能被别人拿到，所以内层还需要乐观锁 |
| T8 | 缓存一致性实验 | 竞争窗口很小，要用注入延迟的办法才能稳定复现 |
| T9 | Lua 滑动窗口限流 | 多条 Redis 命令放进一个 Lua 脚本里执行才是原子的 |
| T10 | MQ 异步、重试队列 | 消息转换失败发生在业务代码之前，要用原始消息监听器才接得住格式错误的消息 |
| T11 | SLA：TTL + 死信 | 同一个队列里消息 TTL 不同会产生队头阻塞，所以按优先级拆队列 |
| T12 | 大模型分类 + 规则兜底 | 分类结果用 `updateById` 写库会把 version 加 1，和抢单冲突，改成定向 UPDATE |
| T13 | SSE + Redis Pub/Sub | 多实例下连接分散在各个实例，广播要经过 Redis |
| 修复 | SSE 让停机多等 30 秒 | 跑完测试 JVM 总要卡 30 秒才退出，查下来是 Tomcat 优雅停机在等 SSE 长连接 |
| T14 | Vue3 坐席台 | 浏览器的 EventSource 不能加请求头，token 只能放在 URL 参数里 |
| T15 | Docker 一键部署 | Nginx 默认会缓冲响应，SSE 必须关掉缓冲才能实时到达 |

## 已知限制与后续可以做的

- **事务提交后发消息不是 100% 可靠**：事务提交后、消息发出前进程挂掉，消息就丢了。目前靠补偿任务定时扫描兜底；更严格的做法是 Outbox 表（消息和业务数据在同一个事务里落库，再由投递任务发送）。
- **RabbitMQ 队列参数不可变**：队列声明后 TTL 不能改，调整 SLA 时限需要新建队列，或者改用延迟消息插件。
- **SSE 的 token 放在 URL 里**：可能出现在 Nginx 访问日志中。生产环境应该改成短期一次性票据或 Cookie。
- 通知目前只写站内通知表，没有接邮件或企业微信。
