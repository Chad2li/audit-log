# audit-log 深度代码审查报告

- 日期：2026-12-12
- 范围：全项目源码（不限 diff）
- 结论：原始 10 条发现；经复核修正后 —— important 6，nit 3，1 条属设计决策确认（非缺陷）

## 复核修正（2026-12-12）

原始报告中第 4、7、8 条的机制/定性有误，按以下复核结论修订，正文已同步：

- **第 4 条**：机制描述错误，降级为 nit（插件组合下的健壮性缺口）。`Interceptor.intercept` 拿到的 `Invocation.target` 是 `Plugin.wrap(target)` 传入的对象，不是 JDK 代理本身；默认链路下 `delegate` 解包能命中真实 `BatchExecutor`（`MybatisDbChangeInterceptorTest.java:267` 的 `batchExecutorIsReportedAsSkippedInsteadOfSilentEmptyDiff` 即为证）。原 PageHelper 复现不成立：`PageInterceptor` 只拦截 `Executor.query`，`update` 直接透传。仅在另一个同样拦截 `Executor.update` 的插件套在我们外层时（如 mybatis-plus 的 `MybatisPlusInterceptor`，取决于注册顺序）才落空。
- **第 7 条**：`BLOCK` 是写进设计的设计决策，不是缺陷（`design.md:394`、`design.md:645`，默认合规优先；`design.md:13` 承诺的是"异常不影响业务返回" + "默认不丢失已提交操作的审计记录"）。reviewer 建议的 `SYNC_FALLBACK` / `DROP_OLDEST` 各有代价，应上升为产品/设计问题讨论，而非按缺陷改默认值。
- **第 8 条**：fail-fast 是设计（`design.md:255`："任何一条不合法则整份快照拒绝生效"），且对合规审计 SDK 而言，规则静默加载失败比启动失败更危险。`target_type` 在 DDL 中是 `VARCHAR(16) NOT NULL DEFAULT 'METHOD'`（`audit-log-mysql.sql:25`），NULL 的 NPE 分支正常 schema 下不可达；"小写导致 IAE"属于非法配置。仅保留"报错定位差"这一点，降级为 nit。
- **原第 10 条（mask）**：原报告把"脱敏"当成 SDK 的合规职责来评估，这是无依据的推断——`now()`/`mask()` 只是 `#fn` 机制的示例函数，代码与设计文档都没有赋予其合规语义。已改写为"示例函数被当成公开 API、非 PHONE 类型行为未定义、且没有扩展通道"。

---

## 修复状态（2026-12-12）

全部 important/nit 已按 TDD 修复，`mvn -o test` 全量通过（BUILD SUCCESS）。

| 编号 | 问题 | 状态 | 回归测试 |
|---|---|---|---|
| 1 | SPEL 子串黑名单误杀合法表达式 | 已修复：删除 `reject()`，安全边界交给 `SimpleEvaluationContext` + 方法白名单 | `SpelSandboxTest.allowsLiteralsContainingForbiddenSubstrings` |
| 2 | 多行 INSERT diff 为 null 且只记 1 行 | 已修复：按列数对占位符分组，每行生成一个 `RowDiff`；`INSERT ... SELECT` 仍走按名兜底 | `MybatisDbChangeInterceptorTest.multiRowInsertRecordsEveryRow` |
| 3 | WHERE 后还有占位符时绑错参数 | 已修复：按 SET/JOIN 段占位符数计算 WHERE 参数偏移，越界直接抛错由拦截器记 skipped | `SqlSupportTest.bindsWhereParametersAfterSetClauseWhenLimitFollows` |
| 4 | `audit.async=false` 时事件无限留存 | 已修复：默认不保留，仅显式传入 `retainLimit` 时按上限保留 | `DirectAuditDispatcherTest` |
| 5 | 自定义 `AuditMetrics` 不生效 | 已修复：`ObjectProvider<AuditMetrics>` 注入 | `AuditMetricsWiringTest` |
| 6 | 每次调用重编译规则模式、重建租户视图 | 已修复：缓存编译后的 `Pattern`；租户视图缓存在当前快照上，快照切换时清空 | `RuleMatcherTest` 全绿 |
| 7 | 插件代理下 `isBatchExecutor` 解包失败 | 已修复：先识别 JDK 代理，从 `InvocationHandler` 的 `target`/`delegate` 继续解包 | `MybatisDbChangeInterceptorTest.batchExecutorBehindAnotherPluginProxyIsStillDetected` |
| 8 | 示例函数被当成公开 API | 已修复：删除 `FnFunctions`；新增 `AuditFunctionRegistry`，`SpelSandbox` 只允许调用注册表内对象，并暴露为可替换的 `@Bean`；`maskColumns` 对未定义类型改为全掩码 | `SpelSandboxTest.callsOnlyRegisteredFunctions`、`AuditFunctionRegistryWiringTest`、`CollectEngineTest.dbLogMasksUnknownColumnTypesCompletely` |
| 9 | 配置非法时报错缺少行标识 | 已修复：异常消息带上 `id`/`rule_code`/原值 | `JdbcAuditConfigSourceTest.invalid*FailsWithRowIdentifier` |
| 10 | 队列满 BLOCK | 按设计保留，未改 | — |

---

## important（复核后成立）

### 1. 合法 SPEL 表达式被当成违规拒绝，导致该调用完全不出审计日志

- 文件：`audit-log-core/src/main/java/io/github/chad2li/audit/core/spel/SpelSandbox.java:56`

`reject()` 用子串黑名单拦截 `T(`、`new `、`@`，任何字面量里带 `@`（如邮箱）或 `new` 的条件/标题/内容表达式都会抛 `AuditSpelException`；`conditionSpelBefore/After` 失败时 `passBefore/passAfter` 返回 false，规则被当作不匹配而静默跳过。

**修法**：删除 `reject()`（`SimpleEvaluationContext` 本身已禁止 `T()`/`new`/`@bean`），或改为对解析后的 AST 做检查。

**复现**：规则 `condition_spel_before = "#ctx.operatorId != 'admin@corp.com'"` → 每次调用都抛 `AuditSpelException` → `passBefore` 返回 false → 该方法永远不产生审计事件，只留一行 warn 日志。

### 2. 多行 INSERT 的审计 diff 全是 null，且只记录 1 行

- 文件：`audit-log-intercept-mybatis/src/main/java/io/github/chad2li/audit/intercept/mybatis/MybatisDbChangeInterceptor.java:132`

`recordInsert` 只在 `insertColumns.size() == mappings.size()` 时按位置取值；`foreach` 拼出的多行 INSERT 两者不等，走按列名从参数对象取值的兜底分支，而参数是 collection/list 包装 Map，`containsKey` 恒为 false。

**修法**：按 VALUES 中 `?` 的个数分组解析多行，或执行后按主键回查实际插入行，并为每行生成一个 `RowDiff`。

**复现**：`insertBatch(list)` 生成 `INSERT INTO t_user(id,name) VALUES (?,?),(?,?)` → 实际写入 2 行 → dbLog 里只有一条 `{id:null, name:null}` 的记录。

### 3. WHERE 之后的占位符会让原值回查绑错参数，静默记录到错误的行

- 文件：`audit-log-intercept-mybatis/src/main/java/io/github/chad2li/audit/intercept/mybatis/SqlSupport.java:228`

`bindWhere` 按 where 文本里 `?` 的个数取 `parameterMappings` 末尾 N 个，WHERE 后还有 `LIMIT ?`（或 where 字面量里含 `?`）时取到的是 LIMIT 的值而不是 WHERE 的值，查询不报错。README 称这种情况会记 skipped，实际是静默产生错误 diff。

**修法**：用 jsqlparser 的参数位置信息（或按 SET 段占位符数偏移）定位 where 参数；无法确定时直接 skip 该表，不要用末尾 N 个。

**复现**：`UPDATE t_user SET name=? WHERE id=? LIMIT ?` 传 `(id=42, limit=1)` → 预查询变成 `WHERE id = 1` → 抓到 id=1 的行作为 original 并按主键回查 → 审计里出现 id=1 的错误变更记录（id=1 不存在时则无记录），不写 `_skipped`。

### 4. audit.async=false 时内存持续增长直到 OOM

- 文件：`audit-log-core/src/main/java/io/github/chad2li/audit/core/dispatch/DirectAuditDispatcher.java:20`

`dispatch()` 把每个事件都追加到实例级的 `synchronizedList`（只有测试用的 `events()` 会读它），生产路径从不清理。

**修法**：只在测试或显式开关下保留事件（构造参数或容量上限），生产路径不要留存。

**复现**：配置 `audit.async: false` 的常驻服务，每天 100 万次被审计调用 → `events` 列表无限增长 → 数小时到数天内堆内存耗尽。

### 5. 用户自定义的 AuditMetrics Bean 完全不生效

- 文件：`audit-log-autoconfigure/src/main/java/io/github/chad2li/audit/autoconfigure/AuditAutoConfiguration.java:218`

`auditEngine()` 把 `metrics` 参数硬编码为 `null`，`AuditEngine` 每次 `count()` 判空后跳过，而 README 与 design.md 都把 `AuditMetrics` 列为扩展点。

**修法**：注入 `ObjectProvider<AuditMetrics>` 并传 `getIfAvailable()`，没有 Bean 时再传 null。

**复现**：宿主实现并注册 `AuditMetrics` Bean，期望统计 `audit.event.total` / `audit.spel.error` → 启动正常、无任何告警，但指标永远为 0。

### 6. 每次方法调用都重算规则匹配，开销与规则数成正比

- 文件：`audit-log-core/src/main/java/io/github/chad2li/audit/core/match/RuleMatcher.java:121`

`AuditMethodInterceptor` 先 `supports()` 再 `intercept()`，`RuleMatcher.candidates` 被调用两次；每次都通过 `forTenant()` 重建整份租户快照，并且 `wildcard()` 对每条规则的每个模式都重新 `Pattern.compile`。

**修法**：按 glob 缓存编译后的 `Pattern`，让 `supports()` 的结果复用到 `intercept`（或去掉 `supports` 调用），并按 `(快照 revision, tenantId)` 缓存 `forTenant` 结果。

**复现**：配置 200 条规则、方法 QPS 1000 → 每次调用约 2000 次 `Pattern.compile` 加 2 次整份快照拷贝 → 审计拦截成为 CPU 热点。

---

## nit

### 7. 插件组合下 isBatchExecutor 可能解包失败，BATCH 审计静默丢失

- 文件：`audit-log-intercept-mybatis/src/main/java/io/github/chad2li/audit/intercept/mybatis/MybatisDbChangeInterceptor.java:210`

`isBatchExecutor` 认 `instanceof BatchExecutor`、类名以 `BatchExecutor` 结尾、以及 `delegate` 字段。默认链路下 `Invocation.target` 就是真实执行器，能命中；但当另一个也拦截 `Executor.update` 的插件（如 mybatis-plus 的 `MybatisPlusInterceptor`，取决于注册顺序）套在我们外层时，`target` 是 JDK 动态代理，三个判断全部落空 → 更新后回查到的还是旧值 → dbLog 为空且不写 `_skipped`，违背 README 承诺。

**修法**：用 `MetaObject`/`InvocationHandler.target` 解包后再判断 Executor 类型，或在 drain 时校验并补记 skipped。

### 8. 示例函数被当成公开 API，非 PHONE 类型的行为没有定义

- 文件：`audit-log-core/src/main/java/io/github/chad2li/audit/core/spel/FnFunctions.java:19`

`FnFunctions` 的 `now()`/`mask()` 是给 `#fn` 机制配的示例函数，不是 SDK 内置的业务语义；`design.md:285` 对 `maskColumns` 只写了"脱敏规则名"，没有定义任何类型集合。但代码把它当 API 用了：

- `mask` 只特判 PHONE（且长度 ≥ 7），其余类型一律 `substring(0,3)+"****"`，长度 5~6 的 PHONE 也落进这个分支。宿主配一个非 PHONE 类型（如 `ID_CARD`）就会得到"保留前 3 个字符"这个没有文档承诺的行为，值 `110101199001011234` 被记为 `"110****"`。
- 没有任何扩展通道：`#fn` 的实现硬编码在 `SpelSandbox`（`SpelSandbox.java:19,46`），方法白名单只认 `FnFunctions`/`AuditCollector`（`SpelSandbox.java:76`），`SpelSandbox` 也没有可供替换的构造参数或 `@ConditionalOnMissingBean` Bean（`AuditAutoConfiguration.java:214`）。设计文档提到的 `AuditFunctionRegistry`（`design.md:433`）在仓库中不存在。

**修法**：核心只保留机制（`#fn` 变量 + 方法白名单 + 函数注册表），把 `now`/`mask` 这类示例函数移到 demo/测试，通过注册表注册；注册表内的函数对象才允许被 SpEL 调用。默认分支在语义未定义时应全掩码，而不是保留前 3 个字符。

### 9. 配置非法时启动报错缺少 rule_code/原值定位

- 文件：`audit-log-config-db/src/main/java/io/github/chad2li/audit/config/db/JdbcAuditConfigSource.java:76`

fail-fast 本身是设计（`design.md:255`），但 `TargetType.valueOf(rs.getString("target_type"))` 失败时抛出的消息不含 `rule_code` 与原值，`args_type_patterns` 解析失败同样缺少行标识，多张表/多行规则时难以定位。正常 schema 下 `target_type` 为 `NOT NULL DEFAULT 'METHOD'`，不存在 NULL 分支问题。

**修法**：在异常消息中带上 `id`/`rule_code` 与原值；不需要改为逐行跳过。

---

## 设计决策确认（非缺陷）

### 10. 队列满时 BLOCK 会阻塞业务线程

- 文件：`audit-log-core/src/main/java/io/github/chad2li/audit/core/dispatch/AsyncAuditDispatcher.java:67`

默认 `overflow-policy=BLOCK`，队列满时 `dispatch()` 调用无超时的 `queue.put()`，业务线程阻塞到存储恢复。这是 `design.md:394`、`design.md:645` 明文写入的合规优先取舍，与 `design.md:13` 的"默认不丢失已提交操作的审计记录"配套。

**建议**：作为产品/设计问题讨论，而非按缺陷修改默认值。`SYNC_FALLBACK` 会让业务线程直接吃存储延迟，`DROP_OLDEST` 会静默丢审计，各有代价；如需改动，应先明确优先级与可配置的超时语义，并同步更新设计文档。
