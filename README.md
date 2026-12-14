# audit-log

面向合规与安全审计场景的 Java 审计日志 SDK。核心只负责规则匹配、采集、渲染与投递，配置源、数据库采集、存储均以插件形式接入；Spring AOP 负责方法级拦截，MyBatis 插件负责表级变更 diff。

升级到本版本前请先阅读 [MIGRATION.md](MIGRATION.md)（存储选择、SPI、指标与事务语义均有破坏性变更）。

## 模块

| 模块 | 说明 |
|---|---|
| `audit-log-core` | 领域模型、SPI、快照合并、规则匹配、SpEL 沙箱、采集/渲染引擎、AOP 与投递 |
| `audit-log-config-annotation` | `@AuditLog` 注解配置源 |
| `audit-log-config-db` | `audit_item` / `audit_rule` 表配置源（MySQL 方言） |
| `audit-log-intercept-mybatis` | MyBatis `Executor.update` 拦截，采集 INSERT/UPDATE/DELETE 行级 diff |
| `audit-log-storage-db` | `audit_log` / `audit_log_extra` 批量存储与清理方法 |
| `audit-log-storage-es` | ES 存储抽象：`EsAuditClient` SPI、文档映射、`EsAuditStore`、`EsAuditCleaner`、`audit.es.*` 配置 |
| `audit-log-storage-es7` | ES 7.x 实现（`RestHighLevelClient`）与自动配置 |
| `audit-log-storage-es8` | ES 8.x 实现（`elasticsearch-java`）与自动配置 |
| `audit-log-autoconfigure` | Spring Boot 自动配置（Java 8 字节码） |
| `audit-log-spring-boot-starter` | Boot 2.x starter（自动配置由 `audit-log-autoconfigure` 的 `AutoConfiguration.imports` 注册） |
| `audit-log-spring-boot3-starter` | Boot 3.x starter（同上） |
| `audit-log-demo` | 示例与集成测试 |

## 快速开始

```xml
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-spring-boot-starter</artifactId>
  <version>1.2.1</version>
</dependency>
<!-- 存储实现必须显式引入且只引入一个：storage-db 或 storage-es7/es8 -->
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-storage-db</artifactId>
  <version>1.2.1</version>
</dependency>
<!-- 需要表级变更采集时 -->
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-intercept-mybatis</artifactId>
  <version>1.2.1</version>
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

## 使用 ES 存储

引入 `audit-log-storage-es7` 或 `audit-log-storage-es8` 即可，没有额外的存储开关：依赖存在时
自动配置会提供对应版本的客户端（优先于 Boot 自带的 ES 自动配置，保证下面的 `audit.es.*` 生效），
`AuditStorageAutoConfiguration` 在 `EsAuditClient` 存在时把存储与清理切换到 ES。

```xml
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-spring-boot-starter</artifactId>
  <version>1.2.1</version>
</dependency>
<!-- 7.x 选 es7，8.x 选 es8，不要同时引入 -->
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-storage-es7</artifactId>
  <version>1.2.1</version>
</dependency>
```

```yaml
audit:
  es:
    uris: [http://127.0.0.1:9200]
    username: elastic          # 可选
    password: changeme         # 可选
    index: audit_log
    auto-create-index: true
    connect-timeout-millis: 1000
    socket-timeout-millis: 30000
    cleanup-batch-size: 1000
```

- 首次写入时按内置映射懒创建索引（`auto-create-index: false` 可关闭，此时索引需自备且字段映射兼容）。
- 文档 `_id` 取 `eventId`，批量写入使用 index（覆盖）语义，重试幂等；部分失败汇总原因后抛出，交由投递器重试/死信。
- 清理沿用 `AuditCleaner.cleanExpired()`，按 `createdAt`（epoch millis）分批 `delete_by_query`，索引不存在时直接返回 0。
- 字段统一 camelCase，`contentJson` 为动态 object，`createdAt` 映射 `date`/`epoch_millis`。
- 同一应用只应引入 es7 或 es8 之一；同时引入会因存在多个 `EsAuditClient` 启动失败。
- 引入本模块后 `audit.es.*` 优先于 `spring.elasticsearch.*`；如需沿用 Boot 的连接配置，请自行定义 `RestHighLevelClient`（7.x）或 `RestClient` / `ElasticsearchClient`（8.x）Bean 覆盖。
- 存储由依赖与 Bean 唯一决定：业务自定义 `AuditStore` Bean 或恰好一个存储实现模块；候选为 0 个或多于 1 个时启动失败，不再静默回退 JDBC。
- 已声明的实现缺少前置 Bean 时同样失败，不回退：`storage-db` 无 `JdbcTemplate`、es7/es8 无 `EsAuditClient`、`audit.config.db-enabled=true` 但未引入 `config-db`。
- 清理器：业务自定义 `AuditCleaner` Bean 优先；否则使用所选存储实现提供的清理器；业务自定义存储且未提供清理器时不注册清理 Bean。

## 多列联合比较（加密随机盐/IV 等）

如果某一列的原始值变化不代表业务含义变化（例如密文每次随机、IV 随之变化），实现
`DbColumnComparator` 并声明它负责的列即可。Spring Boot 会自动发现所有该类型的 Bean，
启动时一次性注册，运行期不再逐次判断：

```java
@Component
public class PhoneComparator implements DbColumnComparator {
    @Override public Map<String, Set<String>> bindings() {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        map.put("t_user", new LinkedHashSet<>(Arrays.asList("phone_cipher", "phone_iv")));
        return map;
    }

    @Override public Set<String> compare(DbValueContext ctx) {
        String before = decrypt(ctx.getOriginalValue("phone_cipher"), ctx.getOriginalValue("phone_iv"));
        String after = decrypt(ctx.getUpdatedValue("phone_cipher"), ctx.getUpdatedValue("phone_iv"));
        return Objects.equals(before, after)
                ? Collections.emptySet()                 // 未变化
                : Collections.singleton("phone_cipher"); // 要记录的字段
    }
}
```

- 注册列不再走默认相等比较；`compare` 可读取整行，返回值决定写入 `update` 的字段。
- 空集合表示未变化；比较器异常按“当前列已变更”处理。
- `bindings()` 支持 `"*"` 通配；同一 `(table, column)` 重复绑定会在启动时失败。
- 非 Spring 环境可用 `DbValueComparatorRegistry` 手动注册，并传给 `MybatisDbChangeInterceptor`。
- SDK 不包含任何加密/IV 语义；这里只是“同一比较器负责的列集合”，不存在独立的“列组”实体，同样适用于金额+币种、拆分字段等场景。

## 配置项

```yaml
audit:
  queue-offer-timeout-millis: 200      # BLOCK 策略下业务线程最长等待时间，超时进死信
  dead-letter:
    path: audit-dead-letter.log
    max-bytes: 10485760                # 单文件上限，超出后轮转
    max-backups: 2
  cache:
    match-candidates: 4096             # 规则候选缓存条数
    tenant-views: 1024                 # 每快照租户视图缓存条数
    expressions: 4096                  # SpEL 表达式缓存条数
    db-comparators: 8192               # 列比较器解析缓存条数
```

- 缓存均为有界 LRU；`0` 表示关闭该缓存。快照内容变化会清空候选与 SpEL 缓存。
- 配置变更后 `SnapshotManager.refresh()` 若内容未变会复用旧快照，不触发重扫。
- 指标名称：`audit.event.total`（带 `tenant`/`rule` 标签）、`audit.queue.depth`、
  `audit.queue.rejected`、`audit.store.write.millis`、`audit.deadletter.count`。

## 运行语义

- **两级 priority**：每个 item 先按 `rule.priority` 取一条 rule，再按 `item.priority` 取一个 item；一次方法调用最多产生 1 条日志。- **租户**：`tenant_id` 空串表示默认租户；租户规则覆盖同 `rule_code` 的默认规则，由 `AuditContextProvider` 提供当前主体。
- **dbLog**：UPDATE 按原 SQL 的 WHERE 查 `original`（含全部列），执行后按 `primaryKey`（默认 `id`，按数据库标识符规则引用，支持保留字/特殊列名；缺失时用 original 去掉 SET 列后的整行）回查并逐列 diff，`update` 只放变化列；INSERT 的 `original` 为空；DELETE 的 `update` 为空。采集失败写 `_skipped`，不影响业务。
- **采集过滤**：`dbLog.<table>` 支持 `includeColumns` → `ignoreColumns` → `maskColumns`；`maxRows` 超限时该表退化为 `{"truncated": true, "rowCount": N}`。
- **事务**：`ALWAYS` 在事务回滚时记录 `status=ROLLED_BACK`；`ON_COMMIT` 仅提交后投递；无事务时立即投递。JDBC 存储使用 `REQUIRES_NEW` 独立事务，业务回滚不会撤销审计行；无事务管理器时退化为自动提交。
- **失败隔离**：审计侧任何异常都不改变业务返回值/异常；存储重试后进入 `AuditFailureHandler`，默认写本地死信文件。

## 扩展点

- `AuditConfigSource`：新增配置源（Nacos、Apollo 等），多个源按 `order()` 合并。
- `AuditStore` / `AuditCleaner`：新增存储（Kafka、文件等）；ES 可直接覆盖 `EsAuditClient`，或覆盖 7.x 的 `RestHighLevelClient`、8.x 的 `RestClient` / `ElasticsearchClient` 来复用宿主客户端。
- `DbChangeSource`：新增非 MyBatis 的数据库采集。
- `DbValueComparator` / `DbColumnComparator`：列级自定义比较，支持多列联合判断。
- `AuditCollector`：`#collector.xxx(...)` 自定义采集器。
- `AuditContextProvider`：提供租户、操作人、IP 等主体信息；缺失时使用空主体。
- `AuditMetrics` / `AuditFailureHandler`：指标与死信处理。

## 测试

```bash
bash test-script/run-all.sh
```

脚本逐个执行模块测试，任一失败返回非 0。集成测试覆盖注解规则、DB 规则、租户覆盖、before/after、SpEL 采集、dbLog 三种语句、事务回滚、异步落库、清理与 priority 只产一条。

真实 MySQL 验证：

```bash
bash test-script/test-mysql.sh
# 默认 127.0.0.1:13306 root，密码由 AUDIT_MYSQL_PASSWORD 提供，可用 AUDIT_MYSQL_* 覆盖
# 只操作 audit_log_it_ 前缀的专用库，连接失败时输出 SKIP
```

`run-all.sh` 会自动包含该脚本；MySQL 不可达时跳过，不影响其余测试。

真实 Elasticsearch 验证（7.x / 8.x 任选其一，脚本会自动识别服务端版本）：

```bash
bash test-script/docker-es.sh start 7      # 或 start 8
bash test-script/test-es.sh                # 默认 127.0.0.1:9200，可用 AUDIT_ES_HOST / AUDIT_ES_PORT 覆盖
bash test-script/docker-es.sh stop all
```

`test-es.sh` 在 ES 不可达时返回 77（SKIP），不会影响 `run-all.sh` 的其余脚本。

## 已知限制

- 原值回查通过“WHERE 中 `?` 的数量取参数映射末尾 N 个”绑定；`UPDATE/DELETE ... WHERE ... LIMIT ?` 这类 WHERE 后仍有占位符的语句会错位，此时记 `skipped`，不影响业务。
- UPDATE 回查主键默认 `id`，可用 `dbLog.<table>.primaryKey` 覆盖；主键值缺失时用 original 去掉 SET 列后的整行定位，仍无法定位则记 `skipped`。
- 单次调用每表最多回查 `dbLog.<table>.maxRows` 行（默认 100，硬上限 10000）；超出时该表降级为 `{"truncated": true, "rowCount": N}`，不保留部分明细。
- 列级比较器按列独立调用；同一逻辑值涉及的伴随列都需要在 `bindings()` 中声明，否则伴随列仍会按默认相等比较。
- MyBatis `ExecutorType.BATCH` 下语句延迟执行，拿不到更新后的行；该表会记 `skipped`（原因 `batch executor ...`），不会产出错误 diff。需要 dbLog 时请使用 SIMPLE/REUSE 执行器。
- 注解规则按方法签名精确匹配；仅当重载方法都带参数时能区分，零参重载与带参重载共存时零参规则仍可能匹配到带参重载，按 priority 选一条。
- `content_json` 的 64 KB 裁剪尚未实现；落库列使用 `MEDIUMTEXT`（16 MB），大 dbLog 不会因 `TEXT` 的 64 KB 上限写失败。
- `ROLLED_BACK` 依赖异步投递（默认 `async: true`）。`async: false` 时存储在 `afterCompletion` 同步写入；JDBC 存储使用独立事务，日志仍会保留，自定义存储需自行保证不加入业务事务。
- `BLOCK` 策略只等待 `audit.queue-offer-timeout-millis`，超时事件进入死信，不会无限阻塞业务线程；极慢存储下仍可能丢弃（转死信）而非保证投递。
- JDBC 存储使用独立事务。同步投递且发生在业务事务内时，会额外占用一条连接；连接池上限为 1 或已被占满时，业务线程会等待连接直到超时。请为连接池预留余量。
- 快照复用只以行为内容为准：来源仅 bump `revision`、行为字段未变时，刷新会复用旧快照，事件中的 `rule_revision`/`item_revision` 到下一次行为变更才更新。
- 未接入 Micrometer，`AuditMetrics` 默认不装配实现。
- ES 存储当前只支持单写（不与数据库双写）；未提供查询 API、ILM/rollover、多索引或按租户分索引。
- ES 只支持 7.x / 8.x 两套官方客户端；ES 不可用时写入按投递策略重试并进入死信，不阻塞业务。
- 未提供查询接口、管理页面与定时清理调度；清理需宿主自行调用 `AuditCleaner.cleanExpired()`。
- Boot 3 starter 只做自动配置注册，`audit-log-autoconfigure` 仍以 Java 8 字节码编译。
