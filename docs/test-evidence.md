# 工单平台测试记录

## 环境与复跑

使用 JDK 17、Maven 和运行中的 Docker。集成测试用 Testcontainers 拉起 `mysql:8.0`、`redis:7-alpine` 和 `rabbitmq:3.13-management-alpine`，测试数据由仓库初始化。AI 分类测试使用模拟客户端。运行以下命令不需要外部模型密钥。

```bash
cd backend
mvn test
mvn test -Dtest=IdempotencyConcurrencyTest,ClaimConcurrencyTest
mvn test -Dtest=CacheConsistencyExperimentTest -Dgroups=experiment -Dsurefire.excludedGroups=
```

普通测试默认排除 `experiment` 标签。缓存实验需要显式运行最后一条命令。

## 历史观测

以下数字来自仓库原有实验记录。本次归档没有新的 Maven 或 Docker 运行报告。

| 场景 | 条件 | 历史结果 | 用例 |
| --- | --- | --- | --- |
| 重复提交 | 10 线程同时用相同用户和 requestId 提交 | 数据库入库 1 条 | [IdempotencyConcurrencyTest](../backend/src/test/java/com/example/ticket/IdempotencyConcurrencyTest.java) |
| 并发抢单 | 4 个坐席同时领取同一工单 | 1 人成功 | [ClaimConcurrencyTest](../backend/src/test/java/com/example/ticket/ClaimConcurrencyTest.java) |
| 缓存一致性 | 对 3 种写库和删缓存顺序各跑 500 轮，用注入延时放大竞争窗口 | 先删缓存 459 次不一致，先写库再删缓存 267 次，加入 500 毫秒后第二次删除为 1 次 | [CacheConsistencyExperimentTest](../backend/src/test/java/com/example/ticket/CacheConsistencyExperimentTest.java) |

前两项的最终状态由测试断言。缓存实验的次数用于对比这组受控条件下的策略，实际业务环境的不一致概率需要单独测量。
