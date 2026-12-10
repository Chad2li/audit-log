# audit-log

面向合规与安全审计场景的 Java 审计日志 SDK。核心只负责规则匹配、采集、渲染与投递，配置源、数据库采集、存储均以插件形式接入；Spring AOP 负责方法级拦截，MyBatis 插件负责表级变更 diff。

## 模块

| 模块 | 说明 |
|---|---|
| `audit-log-core` | 领域模型、SPI、快照合并、规则匹配、SpEL 沙箱、采集/渲染引擎、AOP 与投递 |
| `audit-log-config-annotation` | `@AuditLog` 注解配置源 |
| `audit-log-config-db` | `audit_item` / `audit_rule` 表配置源（MySQL 方言） |
| `audit-log-intercept-mybatis` | MyBatis `Executor.update` 拦截，采集 INSERT/UPDATE/DELETE 行级 diff |
| `audit-log-storage-db` | `audit_log` / `audit_log_extra` 批量存储与清理方法 |
| `audit-log-autoconfigure` | Spring Boot 自动配置（Java 8 字节码） |
| `audit-log-spring-boot-starter` | Boot 2.x starter（`spring.factories`） |
| `audit-log-spring-boot3-starter` | Boot 3.x starter（`AutoConfiguration.imports`） |
| `audit-log-demo` | 示例与集成测试 |

## 快速开始

```xml
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-spring-boot-starter</artifactId>
  <version>1.0.0-SNAPSHOT</version>
</dependency>
<!-- 需要表级变更采集时 -->
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-intercept-mybatis</artifactId>
  <version>1.0.0-SNAPSHOT</version>
</dependency>
```

```yaml
audit:
  base-packages: com.company
  delivery-policy: ALWAYS       # ALWAYS / ON_COMMIT / IMMEDIATE
  async: true                   # 默认异步投递
  queue-capacity: 10000
  batch-size: 100
  overflow-policy: BLOCK        # BLOCK / DROP_OLDEST / SYNC_FALLBACK
  retention:
    days: 180
  dead-letter:
    path: /var/log/audit-dead-letter.log
  config:
    db-enabled: false           # 开启后从 audit_item/audit_rule 读取规则
```

```java
@Service
public class UserService {
    @AuditLog(
        itemCode = "user.update",
        module = "user",
        title = "'更新用户'",
        content = "'用户：' + #args[1]",
        collect = "{\"user.name\":\"#args[1]\",\"dbLog\":{\"t_user\":{"
                + "\"includeColumns\":[\"id\",\"name\",\"phone\"],"
                + "\"maskColumns\":{\"phone\":\"PHONE\"}}}}")
    public void updateName(Long id, String name) { /* ... */ }
}
```

建表脚本：`audit-log-storage-db/src/main/resources/audit-log-storage-mysql.sql`、`audit-log-config-db/src/main/resources/audit-log-mysql.sql`。

## 运行语义

- **两级 priority**：每个 item 先按 `rule.priority` 取一条 rule，再按 `item.priority` 取一个 item；一次方法调用最多产生 1 条日志。
- **租户**：`tenant_id` 空串表示默认租户；租户规则覆盖同 `rule_code` 的默认规则，由 `AuditContextProvider` 提供当前主体。
- **dbLog**：UPDATE 按原 SQL 的 WHERE 查 `original`（含全部列），执行后按主键（无主键时用 original 去重后的整行）回查并逐列 diff，`update` 只放变化列；INSERT 的 `original` 为空；DELETE 的 `update` 为空。采集失败写 `_skipped`，不影响业务。
- **采集过滤**：`dbLog.<table>` 支持 `includeColumns` → `ignoreColumns` → `maskColumns`；`maxRows` 超限时该表退化为 `{"truncated": true, "rowCount": N}`。
- **事务**：`ALWAYS` 在事务回滚时记录 `status=ROLLED_BACK`；`ON_COMMIT` 仅提交后投递；无事务时立即投递。
- **失败隔离**：审计侧任何异常都不改变业务返回值/异常；存储重试后进入 `AuditFailureHandler`，默认写本地死信文件。

## 扩展点

- `AuditConfigSource`：新增配置源（Nacos、Apollo 等），多个源按 `order()` 合并。
- `AuditStore` / `AuditCleaner`：新增存储（ES、Kafka、文件）。
- `DbChangeSource`：新增非 MyBatis 的数据库采集。
- `AuditCollector`：`#collector.xxx(...)` 自定义采集器。
- `AuditContextProvider`：提供租户、操作人、IP 等主体信息；缺失时使用空主体。
- `AuditMetrics` / `AuditFailureHandler`：指标与死信处理。

## 测试

```bash
bash test-script/run-all.sh
```

脚本逐个执行模块测试，任一失败返回非 0。集成测试覆盖注解规则、DB 规则、租户覆盖、before/after、SpEL 采集、dbLog 三种语句、事务回滚、异步落库、清理与 priority 只产一条。

## 已知限制

- 原值回查通过“WHERE 中 `?` 的数量取参数映射末尾 N 个”绑定；`UPDATE/DELETE ... WHERE ... LIMIT ?` 这类 WHERE 后仍有占位符的语句会错位，此时记 `skipped`，不影响业务。
- UPDATE 回查主键固定为 `id`；无 `id` 列时用 original 去掉 SET 列后的整行定位，仍无法定位则记 `skipped`。`primaryKey` 配置暂未接入。
- 单次调用每表最多回查 100 行（`MAX_ROWS`），超出不记录。
- MyBatis `ExecutorType.BATCH` 下语句延迟执行，拿不到更新后的行；该表会记 `skipped`（原因 `batch executor ...`），不会产出错误 diff。需要 dbLog 时请使用 SIMPLE/REUSE 执行器。
- 注解规则按方法签名精确匹配；仅当重载方法都带参数时能区分，零参重载与带参重载共存时零参规则仍可能匹配到带参重载，按 priority 选一条。
- `content_json` 的 64 KB 裁剪尚未实现。
- `ROLLED_BACK` 依赖异步投递（默认 `async: true`）。`async: false` 时存储写在业务事务的 `afterCompletion` 中，回滚事务会连同日志一起回滚。
- 未接入 Micrometer，`AuditMetrics` 默认不装配实现。
- 未提供查询接口、管理页面与定时清理调度；清理需宿主自行调用 `AuditCleaner.cleanExpired()`。
- Boot 3 starter 只做自动配置注册，`audit-log-autoconfigure` 仍以 Java 8 字节码编译。
