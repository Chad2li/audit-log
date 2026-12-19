# audit-log

面向合规与安全审计场景的 Java 审计日志 SDK（2.1.0）。核心只负责规则匹配、采集、渲染与投递；配置源、数据库采集、存储均以插件形式接入。Spring AOP 负责方法级拦截（METHOD），MyBatis 插件负责表级变更 diff（DB）。

2.0 是非兼容版本：只保留 **METHOD**（业务方法）与 **DB**（表级 INSERT/UPDATE/DELETE）两种规则，单条规则不跨类型，两类规则可以同时存在。不再支持 `collect.dbLog`、`maskColumns`、`conditionBefore/After` 和单值 `targetKey`。升级前请阅读 [MIGRATION.md](MIGRATION.md)。

## 模块

| 模块 | 说明 |
|---|---|
| `audit-log-core` | 领域模型、SPI、快照合并、规则匹配、SpEL 沙箱、METHOD/DB 引擎、投递 |
| `audit-log-config-annotation` | `@AuditLog` 注解配置源；`audit.table-rules` properties/yml DB 规则配置源 |
| `audit-log-config-db` | `audit_item` / `audit_rule` 表配置源（METHOD + DB） |
| `audit-log-intercept-mybatis` | MyBatis `Executor.update` 拦截，采集 INSERT/UPDATE/DELETE 行级 diff |
| `audit-log-storage-db` | `audit_log` / `audit_log_extra` 批量存储与清理 |
| `audit-log-storage-es` | ES 存储抽象：`EsAuditClient` SPI、文档映射、`EsAuditStore`、`EsAuditCleaner` |
| `audit-log-storage-es7` | ES 7.x 实现（`RestHighLevelClient`）与自动配置 |
| `audit-log-storage-es8` | ES 8.x 实现（`elasticsearch-java`）与自动配置 |
| `audit-log-autoconfigure` | Spring Boot 自动配置（Java 8 字节码） |
| `audit-log-spring-boot-starter` | Boot 2.x starter |
| `audit-log-spring-boot3-starter` | Boot 3.x starter |
| `audit-log-demo` | 示例与集成测试 |

自 2.0.4 起，各插件模块通过自身 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 注册自动配置；`audit-log-autoconfigure` 只装配核心、Advisor、存储选择与缺模块提示，不内嵌插件类。starter 不传递任何存储实现，需显式引入且只引入一个存储模块。

## 快速开始

```xml
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-spring-boot-starter</artifactId>
  <version>2.1.0</version>
</dependency>
<!-- 存储实现必须显式引入且只引入一个：storage-db 或 storage-es7/es8 -->
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-storage-db</artifactId>
  <version>2.1.0</version>
</dependency>
<!-- 需要表级 DB 审计时 -->
<dependency>
  <groupId>io.github.chad2li</groupId>
  <artifactId>audit-log-intercept-mybatis</artifactId>
  <version>2.1.0</version>
</dependency>
```

```yaml
audit:
  base-packages: com.company
  delivery-policy: ALWAYS       # ALWAYS / ON_COMMIT / IMMEDIATE
  async: true
  queue-capacity: 10000
  batch-size: 100
  overflow-policy: BLOCK        # BLOCK / DROP_OLDEST / SYNC_FALLBACK
  table-audit:
    max-rows: 100               # DB 规则全局默认，单规则可覆盖，硬上限 10000
  retention:
    days: 180
  dead-letter:
    path: /var/log/audit-dead-letter.log
  config:
    db-enabled: false           # 开启后从 audit_item/audit_rule 读取 METHOD + DB 规则
```

建表脚本：

- 存储：`audit-log-storage-db/src/main/resources/audit-log-storage-mysql.sql`
- 配置：`audit-log-config-db/src/main/resources/audit-log-mysql.sql`

## METHOD 规则

METHOD 规则拦截 Spring Bean 方法，只记录业务字段，不采集表变更。声明方式为 `@AuditLog` 或 `audit_rule.target_type='METHOD'`。

```java
@AuditLog(
    itemCode = "user.update",
    module = "user",
    title = "'更新用户'",
    content = "'用户：' + #args[1]",
    collect = "{\"name\":\"#args[1]\","
            + "\"userId\":\"#args[0]\","
            + "\"targetKeys\":{\"userId\":\"#args[0]\"}}",
    condition = "#result != null")
public void updateName(Long id, String name) { /* ... */ }
```

配置表的 `condition_json`：

```json
{
  "classPattern": "com.foo..*Service",
  "methodPattern": "update*|save*",
  "annotationPattern": "io.github.chad2li.audit.config.annotation.AuditLog",
  "argsTypePatterns": ["java.lang.Long", "java.lang.String"],
  "returnTypePattern": null,
  "excludePattern": null,
  "condition": "#result == true and #args[0] != null"
}
```

- 方法执行完成后求 `condition`，变量 `#args`、`#result`、`#error`、`#ctx`、`#method`；不再有 before/after。
- `collect_json` 采集业务字段；`targetKeys` 为“名称→SpEL”对象，在采集后求值，支持 `#args/#result/#ctx/#collect`。
- 候选按 item priority、item_code 排序，每个 item 取 priority 最小的规则；第一条 condition 通过的产生 1 条事件后停止。

## DB 规则（表级）

DB 规则只拦截 MyBatis `Executor.update`，按表名与 INSERT/UPDATE/DELETE 全局采集，不需要给业务方法加注解。

配置表规则：

```sql
-- audit_rule.condition_json
{"table":"t_user","operations":["INSERT","UPDATE","DELETE"],
 "condition":"#changed['status'] != null and #update['status'] == 0"}

-- audit_rule.collect_json
{"includeColumns":["id","name","phone"],
 "ignoreColumns":["updated_at"],
 "primaryKey":"id",
 "maxRows":100,
 "targetKeys":["id","user_code"]}
```

yml/properties 规则（`audit.table-rules`，仅默认租户）：

```yaml
audit:
  table-rules:
    - table: t_user
      item-code: USER_CHANGE
      module: user
      title: "'用户变更'"
      content: "'用户：' + (#collect['update']['name'] ?: #collect['original']['name'])"
      operations: [UPDATE, DELETE]
      condition: "#changed['status'] != null"
      include-columns: [id, name, phone]
      ignore-columns: [updated_at]
      primary-key: id
      max-rows: 100
      target-keys: [id, user_code]
      priority: 100
      item-priority: 100
      enabled: true
      # rule-code: USER_CHANGE_T_USER
```

逐行 condition 变量：

- `#original`：变更前完整行（INSERT 为空 Map）；
- `#update`：变更后完整行（UPDATE 为回查整行，INSERT 为插入值，DELETE 为空 Map）；
- `#changed`：变化列 Map（DELETE 为空）；
- `#table`、`#operation`、`#ctx`。

条件在 `includeColumns`/`ignoreColumns` 过滤之前求值。每行最多产生一条 DB 事件。

`content_json`（`content_schema_version=2`）示例：

```json
{"table":"t_user","operation":"UPDATE",
 "original":{"id":1,"name":"张三","phone":"13800000000"},
 "update":{"name":"李四"}}
```

`audit_log.target_key_json` 记录配置的多个业务主键的最新值，如 `{"id":1,"user_code":"U001"}`；UPDATE 即使没有修改主键列也记录回查后的最新值，DELETE 记录删除前值，INSERT 记录插入值/生成键。超限事件为空对象 `{}`。

`maxRows` 超限时，保留前 N 条行事件，并为每条被截断规则额外写 1 条超限事件：

```json
{"table":"t_user","operation":"UPDATE","truncated":true,"rowCount":101,"recordedRows":100}
```

INSERT/UPDATE/DELETE 均按行产生事件；不可安全解析的 SQL、`ExecutorType.BATCH`、审计自身表会记 `audit.db.skipped` 后放行。审计侧异常不影响业务。

## 存储

### JDBC

`audit_log` 增加 `target_type`、`title`、`content`、`target_key_json`；`audit_log_extra` 保存 `content_json` 与 `content_schema_version`（METHOD=1，DB=2）。JDBC 存储使用 `REQUIRES_NEW` 独立事务，业务回滚不会撤销审计行。

### Elasticsearch 7/8

引入 `audit-log-storage-es7` 或 `audit-log-storage-es8` 之一，配置 `audit.es.*`：

```yaml
audit:
  es:
    uris: [http://127.0.0.1:9200]
    username: elastic          # 可选
    password: changeme         # 可选
    index: audit_log           # 静态索引名或日期模板，如 audit_log-{yyyyMMdd}
    auto-create-index: true
    index-cache-ttl-seconds: 300   # 具体索引就绪缓存秒数；<=0 每次写入校验
    ilm:
      enabled: true            # 动态 + auto-create=true 时创建并挂载 ILM
      policy-name:             # 默认 <base>-policy
      policy-body:             # 可选，完整 ILM 策略 JSON（含 policy）；默认按 retention.days 删除
```

`audit.es.index` 支持的时间占位符（按事件 `createdAt` 与 JVM 默认时区渲染，可组合在 `{...}` 中）：`yyyy`、`yy`、`MM`、`dd`、`HH`、`mm`、`ss`、`Q`（输出 `q1`~`q4`）、`q`（输出 `1`~`4`）。示例：`audit_log-{yyyyMMdd}` → `audit_log-20261219`；`audit_log-{yyyyMM}`；`audit_log-{yyyyQ}` → `audit_log-2026q4`；`audit_log-{yyyy}`。动态模板要求首个 `{` 前为字面量前缀且以 `-`、`_` 或 `.` 结尾；未闭合括号、空 `{}`、未知 token 等配置错误在启动时抛 `IllegalArgumentException`。

**租户自动注入**：`tenantId` 非空必须匹配 `^[a-z0-9][a-z0-9._-]*$`，否则写入抛 `IllegalArgumentException` 进入重试/死信。动态模板下租户插在基础名与日期之间：无租户 `abc-20261219`，租户 `t1` → `abc-t1-20261219`；静态索引名 `abc` 无租户为 `abc`、租户 `t1` 为 `abc-t1`。业务无租户时索引名与原配置一致。

**三种模式**：

| `index` | `auto-create-index` | 行为 |
|---|---|---|
| 静态（如 `abc`） | `false` | 直接写解析后的索引；不创建任何基础设施 |
| 静态 | `true` | 首次写前按需创建具体索引（有租户时各租户独立索引）；不建模板/别名/ILM |
| 动态（如 `abc-{yyyyMMdd}`） | `false` | 只解析并写入预建索引；不创建模板/别名/ILM |
| 动态 | `true` | 首次写前自动引导：ILM 策略（默认 `<base>-policy`，`delete` 阶段为 `audit.retention.days`）、索引模板 `<base>-template`（mappings 同步、priority 200、不写别名），并为每个具体索引挂查询别名（幂等，预存在索引补写 ILM 设置与别名） |

动态 + `auto-create-index=true` 的查询别名使用双分隔符：无租户 `<base>--`，租户 `t1` `<base>--t1`。按别名查询即可覆盖该租户（或无租户）所有周期索引，例如 `GET /abc--t1/_search`。清理行为：动态 + auto=true + ILM 启用时由 ILM 删除阶段负责，`EsAuditCleaner` 直接返回 `CleanResult(0,0,false)`；其余模式枚举具体索引（动态匹配 `<prefix>*`，静态覆盖 `abc` 与 `abc-*`）按 `createdAt` 批删。

自定义命名策略可注册 `EsIndexNameStrategy` Bean 覆盖默认 `TemplateEsIndexNameStrategy`：

```java
@Bean
public EsIndexNameStrategy esIndexNameStrategy() {
    return new EsIndexNameStrategy() {
        @Override public String resolve(EsIndexNameContext ctx) {
            String tenant = ctx.getTenantId() == null ? "" : ctx.getTenantId();
            return "audit-" + (tenant.isEmpty() ? "" : tenant + "-") + "custom";
        }
        @Override public boolean dynamic() { return true; }
        @Override public String baseName() { return "audit"; }
        @Override public String indexPattern() { return "audit-*"; }
        @Override public String aliasOf(EsIndexNameContext ctx, String resolvedIndex) {
            return "audit--" + (ctx.getTenantId() == null ? "" : ctx.getTenantId());
        }
    };
}
```

框架统一校验策略输出的索引名、别名（`^[a-z0-9][a-z0-9._-]*$`，≤255）及租户子串边界；动态策略必须提供合法 `indexPattern()`，动态且 auto=true 还需 `baseName()` 与别名。自定义静态策略用于清理时建议同时返回 `baseName()`。

**升级注意**：已有部署若 `tenantId` 非空，升级后写入会从 `audit_log` 变为 `audit_log-<tenant>`；旧数据不会自动迁移，清理会同时覆盖新索引与旧的 `audit_log` / `audit_log-*`。ES8 管理请求优先从 `ElasticsearchClient` 的 `RestClientTransport` 提取低层 `RestClient`，非 REST transport 时回退到容器中的 `RestClient` Bean，二者都没有则启动失败。

文档使用 camelCase，新增 `targetType`（keyword）与 `targetKeyJson`（flattened）。删除旧 `targetKey` 字段。存储仍由依赖与 Bean 唯一决定：业务自定义 `AuditStore` Bean 或恰好一个存储实现模块；0 个或多于 1 个启动失败。

## 多列联合比较

如果密文/IV 随机会变化但业务明文未变，实现 `DbColumnComparator` 并声明负责列：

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
                ? Collections.emptySet()
                : Collections.singleton("phone_cipher");
    }
}
```

- 空集合表示未变化；比较器异常按“当前列已变更”处理。
- `bindings()` 支持 `"*"`；同一 `(table, column)` 重复绑定启动失败。
- 返回的字段必须存在于回查整行，否则忽略并告警。

## 配置项

```yaml
audit:
  queue-offer-timeout-millis: 200
  dead-letter:
    path: audit-dead-letter.log
    max-bytes: 10485760
    max-backups: 2
  table-audit:
    max-rows: 100
  cache:
    match-candidates: 4096
    tenant-views: 1024
    expressions: 4096
    db-comparators: 8192
  refresh-interval-millis: 0    # >0 时启用快照定时刷新（audit-snapshot-refresher 守护线程）
```

缓存均为有界 LRU；`0` 表示关闭该缓存。快照按内容哈希复用，变化后候选与 SpEL 缓存整体失效。`SnapshotRefresher` 提供单飞刷新、刷新版本号、前后钩子与 `audit.snapshot.refresh`/`audit.snapshot.changed` 指标，业务也可注入该 Bean 手工触发刷新。`AuditCleanupScheduler` 可按固定延迟驱动 `AuditCleaner`，默认不自动开启后台清理。

## 覆盖的异步执行器

`AuditExecutor` SPI 默认实现为单线程守护执行器。业务可覆盖 Bean，在 `execute` 中包装任务以注入 MDC/traceId：

```java
@Bean
public AuditExecutor auditExecutor() {
    return new MyTracingAuditExecutor();
}
```

`AsyncAuditDispatcher` 在 shutdown 时调用 `AuditExecutor.shutdown(timeout)`；业务实现负责停止消费任务，但不应强制关闭共享线程池。

## 运行语义

- **两级 priority**：每个 item 先按 rule.priority 取一条，再按 item.priority 取一个 item；METHOD 一次调用最多 1 条日志，DB 每行最多 1 条。
- **租户**：`tenant_id` 空串为默认租户；租户规则覆盖同 `rule_code` 的默认规则。
- **规则选择**：METHOD 与 DB 都按候选顺序求后置 condition，第一条通过的产生事件并停止。
- **事务**：`ALWAYS` 回滚时把状态改为 `ROLLED_BACK`；`ON_COMMIT` 仅提交后投递；`IMMEDIATE` 或无事务立即投递；一条语句的多行事件只注册一个事务同步。
- **失败隔离**：审计侧任何异常不改变业务返回值/异常；存储失败进入 `AuditFailureHandler` 死信。

## 指标

`audit.db.statement.candidates`、`audit.db.row.emitted`、`audit.db.row.filtered`、`audit.db.row.missing`、`audit.db.truncated`、`audit.db.skipped`、`audit.db.error`、`audit.spel.error`、`audit.event.total`（tag 含 tenant/rule/type）。

## 测试

```bash
mvn -o clean test              # 单元 + H2 集成
bash test-script/run-all.sh    # 模块/功能脚本全量
```

真实 MySQL（4 条确定性数据逐列比对）：

```bash
AUDIT_MYSQL_PASSWORD=... bash test-script/test-mysql.sh
# 默认 127.0.0.1:13306 root，可用 AUDIT_MYSQL_* 覆盖；只操作 audit_log_it_ 前缀库
AUDIT_MYSQL_PASSWORD=... bash test-script/test-real-mysql-edge.sh
```

脚本公共函数集中在 `test-script/lib.sh`；设置 `AUDIT_REQUIRE_REAL=1` 时真实环境不可用会失败而非跳过。CI（`.github/workflows/ci.yml`）包含 JSqlParser 4.6/5.x 单元矩阵与真实 MySQL 8 + ES7/ES8 集成任务。

真实 Elasticsearch（默认同时探测 9200/9201，自动识别 7.x/8.x）：

```bash
bash test-script/docker-es.sh start 7
bash test-script/docker-es.sh start 8
bash test-script/test-es.sh
bash test-script/docker-es.sh stop all
```

功能脚本可单独复用：`test-method-rules.sh`、`test-table-rules.sh`、`test-table-interceptor.sh`、`test-max-rows.sh`、`test-mixed-scenarios.sh`。

## 已知限制

- DB 只覆盖 MyBatis；JdbcTemplate、JPA、存储过程、手写连接不采集；不审计 SELECT。
- 2.0 不做脱敏；日志按数据库原值记录，需通过 `includeColumns`/`ignoreColumns` 控制敏感列。
- 启用 DB 规则后每条写语句都会经 JSqlParser 解析；不可安全解析的形态（JOIN/LIMIT 的 UPDATE/DELETE、多表、子查询、INSERT...SELECT/SET、ON DUPLICATE KEY、REPLACE）跳过。
- `ExecutorType.BATCH` 下无法回查新值，记 skipped。
- 未显式排序时，超限保留的“前 maxRows 行”由数据库返回顺序决定。
- UPDATE 回查依赖主键（默认 `id`，可配）；主键缺失时用原行去掉 SET 列定位，仍失败记 `audit.db.row.missing`。
- 未使用 `useGeneratedKeys` 的数据库自增主键不会出现在 INSERT 的 `target_key_json`。
- yml 表规则只支持默认租户；租户覆盖需配置表。
- METHOD 的 condition 在方法返回后求值，只决定是否记录，不能阻止业务执行。
- 未提供查询 API、管理页面、ILM/rollover；可手工调用 `AuditCleaner.cleanExpired()` 或使用 `AuditCleanupScheduler` 驱动清理。
- ES mapping 使用 `targetKeyJson: flattened`（ES 7.3+ 与 8.x 支持），未实现低版本 ES 的 `object(enabled=false)` 自动回退。
- Boot 3 starter 只做自动配置注册；`audit-log-autoconfigure` 仍按 Java 8 字节码编译。
