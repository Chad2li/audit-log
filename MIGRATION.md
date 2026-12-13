# 迁移说明（1.2.0 加固版）

本版本以“装配边界 → 热路径 → 投递可靠性”为主线，包含若干破坏性变更。升级前请逐项确认。

## 1. 存储由依赖决定，starter 不再打包存储

- `audit-log-spring-boot-starter` 只提供自动配置与注解配置源，不再传递任何 `audit-log-storage-*`。
- 使用方必须显式引入且只引入一个存储实现：
  - `audit-log-storage-db`（需要 `JdbcTemplate`）
  - `audit-log-storage-es7` 或 `audit-log-storage-es8`（需要对应客户端 Bean）
- 以下情况启动期直接失败，不再静默回退或无操作：
  - 没有任何 `AuditStore` Bean，也没有存储实现模块；
  - 同时存在多个存储实现或业务 `AuditStore` Bean；
  - 已引入某个实现但缺少其前置 Bean（无 `JdbcTemplate`、无 `EsAuditClient`）；
  - `audit.config.db-enabled=true` 但未引入 `audit-log-config-db`。
- `audit.storage` 属性不存在；不要再用属性切换存储。
- 原有 `no-op` 存储已删除。

## 2. 自动配置拆分与注册方式

- `AuditAutoConfiguration` 不再存在，拆为 `AuditCoreAutoConfiguration`、`AuditAdvisorAutoConfiguration`、
  `AuditAnnotationAutoConfiguration`、`AuditJdbcConfigAutoConfiguration`、`AuditMybatisAutoConfiguration`、
  `AuditStorageAutoConfiguration`。
- 注册方式改为 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`，
  删除 `spring.factories`；最低 Spring Boot 2.7。
- 不再由自动配置添加 `@EnableAspectJAutoProxy`，依赖 Boot 默认 AOP。

## 3. SPI 变更

- `AuditInterceptor.supports` 删除；自定义拦截器只需实现 `AuditInterceptor#intercept`。
- `SnapshotManager#current()` 返回内部 `CompiledSnapshot`（实现 `AuditSnapshot`）。直接调用 `current()`
  并声明为 `AuditSnapshot` 的代码仍可编译，但建议按 `AuditSnapshot` 接口使用。
- `DirectAuditDispatcher` 构造器新增失败处理器/指标重载；原构造器保留。
- `JdbcAuditStore` 不再使用 `@Transactional`；改为可选 `PlatformTransactionManager` +
  `REQUIRES_NEW` 独立事务。无事务管理器时自动提交。
- `AuditMetrics` 新增带 tag 的默认方法，旧实现无需改动；新代码可通过 tag 区分租户/规则/存储/策略。

## 4. 行为变化

- `OverflowPolicy.BLOCK` 最长等待 `audit.queue-offer-timeout-millis`（默认 200ms），超时事件进入
  `AuditFailureHandler` 并计数 `audit.queue.rejected`，不再无限阻塞业务线程。
- 死信文件按大小轮转（默认 10MB、2 个备份），单行 JSON；轮转失败时截断，避免无界增长。
- 快照刷新按内容哈希复用：行为内容未变时不重建快照，候选缓存与租户视图不失效。
- 各类缓存有界且可配：`audit.cache.match-candidates`、`tenant-views`、`expressions`、`db-comparators`。

## 5. 数据库

- `JdbcAuditStore` 写入使用独立事务，业务事务回滚不会撤销审计行。
- 同步投递且发生在业务事务内时会额外占用一条连接；请保证连接池余量（至少 2 条），
  否则业务线程可能等待连接直到超时。
- 建表脚本与旧版本一致：`audit-log-storage-db/src/main/resources/audit-log-storage-mysql.sql`。
- 同一 `event_id` 重复写入仍只落一行（依赖表上的唯一键），升级不需要数据迁移。

## 6. 指标

新增/统一指标名：

| 指标 | 类型 | 标签 |
| --- | --- | --- |
| `audit.event.total` | counter | `tenant`、`rule` |
| `audit.queue.depth` | gauge | `policy` |
| `audit.queue.rejected` | counter | `policy` |
| `audit.store.write.millis` | timer | `storage` |
| `audit.deadletter.count` | counter | `storage` |

旧的无 tag 指标名保持不变；只实现无 tag 方法的宿主继续工作。

## 7. 验证

```bash
mvn -o clean test
bash test-script/run-all.sh
```

ES/MySQL 脚本在无实例时返回 77（SKIP），不计为失败。
