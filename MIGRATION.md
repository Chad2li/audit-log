# 迁移说明

## 2.1.0

- ES 存储新增动态索引名策略（`audit.es.index` 支持日期占位符）、租户自动注入、模板/别名/ILM 托管与多索引清理。
- **行为变化**：ES 存储中 `tenantId` 非空的审计事件，索引名会在原索引名后追加租户段（静态 `audit_log` → `audit_log-<tenant>`；动态 `abc-{yyyyMMdd}` → `abc-<tenant>-yyyyMMdd`）。历史数据不会自动迁移；清理同时覆盖 `audit_log` 与 `audit_log-*`。如依赖旧行为请先评估索引与查询。
- 自定义 `EsAuditClient` 若需动态清理或模板/别名/ILM 托管，需实现新增的 default SPI 方法；静态无租户写入保持兼容。

## 2.0.0（非兼容）

2.0 只保留 **METHOD**（业务方法）与 **DB**（表级 INSERT/UPDATE/DELETE）两种规则，单条规则不跨类型；两类规则可在同一应用共存，但产生独立事件。

必须处理：

- **DDL 重建**：按 `audit-log-config-db/src/main/resources/audit-log-mysql.sql` 与 `audit-log-storage-db/src/main/resources/audit-log-storage-mysql.sql` 重建表；`audit_rule` 新增 `target_type/condition_json/collect_json`，删除旧匹配列；`audit_log` 新增 `target_type/title/content/target_key_json`，删除单值 `target_key`。
- `condition_json`：METHOD 为方法匹配 + 单段 `condition`；DB 为 `{table, operations, condition}`。删除 before/after。
- `collect_json`：METHOD 删除 `dbLog`，新增可选 `targetKeys` 对象；DB 为 include/ignore/primaryKey/maxRows/targetKeys。删除 `maskColumns`。
- `@AuditLog`：删除 `conditionBefore/conditionAfter`，新增单个 `condition`。
- 事务回滚仍由 ALWAYS 策略置 `ROLLED_BACK`；DB 事件与 METHOD 事件共享投递策略。
- 不再支持“业务方法 + 表 diff 合并到一条日志”；需要时分别声明 METHOD 与 DB 规则。

不提供旧配置解析或数据搬移工具。

## 1.2.0（加固版）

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

## core 的 Spring 适配层依赖边界（2.0.4）

`audit-log-core` 不依赖 Spring Boot，但保留少量 Spring 适配以支持 AOP 与事务联动：

- `io.github.chad2li.audit.core.aop`：Spring AOP/AspectJ 适配（`Advisor`、`MethodInterceptor`、切点生成）。
- `io.github.chad2li.audit.core.engine.AuditEventPublisher`：`spring-tx` 事务同步适配。
- `io.github.chad2li.audit.core.spel` / `config`：Spring Expression 表达式解析与 `RuleConfigParser` 的 Jackson 配置解析。

领域模型、SPI、快照、匹配与投递逻辑仅依赖 JDK/Jackson/SLF4J；不启用 AOP 的宿主可直接使用这些组件，或通过 `audit.base-packages` 为空禁用 Advisor。插件自动配置自 2.0.4 起由各模块通过 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 自行注册。
