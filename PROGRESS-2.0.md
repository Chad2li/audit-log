# 审计日志 2.0 实现进度

- 设计文档：docs/superpowers/specs/2026-12-14-table-audit-2.0-design.md
- 目标：按 2.0 设计（METHOD + DB 双规则、表级全局审计）完成实现、真实 MySQL/ES 验证、集成测试、提交、发布与阿里云拉取验证。
- 约束：Java 8 字节码；非兼容覆盖 2.0.0；真实 MySQL 127.0.0.1:13306 (root/123456)；ES7/ES8；测试脚本目录 test-script。

## 任务状态

| # | 任务 | 状态 | 证据/备注 |
|---|------|------|-----------|
| 1 | 代码基线调研、进度文档 | 完成 | 已核对设计文档与全部模块源码 |
| 2 | 核心模型与配置解析/校验（AuditRule/AuditEvent/AuditExecutor/AuditEventPublisher） | 完成 | 新增 RuleConfigParser/DbRuleConfig/DbCollectConfig/MethodRuleConfig；AuditRule 删旧匹配列；AuditEvent 改 targetType+targetKeyJson；AuditExecutor/SingleThreadAuditExecutor/AuditEventPublisher 完成 |
| 3 | CompiledSnapshot/SnapshotManager/RuleMatcher/DbRuleMatcher | 完成 | 快照编译 JSON 配置、primaryKey 一致性校验；DbRuleMatcher 表规则缓存/候选排序 |
| 4 | AuditEngine 后置 condition、CollectEngine 去除 dbLog/mask、METHOD targetKeys | 完成 | 单段 condition（args/result/error/ctx/method）；CollectEngine 支持 targetKeys，拒绝 dbLog/maskColumns |
| 5 | TableAuditEngine、DbPlan、逐行 event、maxRows/超限、target_key_json | 完成 | 逐行 condition、候选配额、超限事件、content_json v2、target_key_json 最新值 |
| 6 | AsyncAuditDispatcher + 可覆盖 AuditExecutor | 完成 | 构造注入 AuditExecutor，shutdown 契约与单线程默认实现完成 |
| 7 | MyBatis 拦截器重写与 SqlSupport 安全形态/生成键 | 完成 | 主代码完成：解析安全形态判定、前后镜像、diff、生成键、黑名单、BatchExecutor 跳过；待测试验证 |
| 8 | JDBC 配置源新列；annotation 模块 AuditLog condition + PropertiesAuditConfigSource | 完成 | JdbcAuditConfigSource 读取 condition_json/collect_json；新增 PropertiesAuditConfigSource |
| 9 | JDBC 存储新表结构/列；ES 文档与 mapping | 完成 | JdbcAuditStore 新列与 content_schema_version/target_key_json；ES targetType/targetKeyJson(flattened) |
| 10 | autoconfigure 装配（TableAuditEngine/AuditExecutor/yml 源） | 完成 | 新增 bean：AuditExecutor/RenderEngine/AuditEventPublisher/DbRuleMatcher/TableAuditEngine/PropertiesAuditConfigSource；MyBatis 装配改为注入 TableAuditEngine |
| 11 | DDL 更新（带注释）、版本号 2.0.0 | 完成 | 配置库/存储库/demo H2/MySQL schema 带注释；全部 pom 升级 2.0.0 |
| 12 | 单元测试更新与新增 | 完成 | 全量 `mvn -o clean test` 通过：core 80、config-annotation 7、config-db 4、storage-db 10、storage-es 21、es7 16(1 skip)、es8 17(1 skip)、intercept-mybatis 32、autoconfigure 21、demo 15 |
| 13 | demo 改造（纯 METHOD、纯 DB、yml DB）与集成测试 | 完成 | AuditIntegrationTest（纯 DB 配置表 5 场景）、FullScenarioTest（METHOD/租户/condition/SpEL/DB 共存/回滚/异常/yml 增删改/maxRows/清理器 10 场景）、RealMysqlRowVerificationTest（真实 MySQL 逐条行验证，未传 URL 时跳过） |
| 14 | test-script 模块化脚本更新 | 完成 | 新增 test-method-rules/test-table-rules/test-table-interceptor/test-max-rows/test-mixed-scenarios 均通过；test-mysql 增强为全场景+真实 MySQL 4 条确定性行 SQL 比对；test-es 支持 ES7(9200)+ES8(9201) 矩阵 |
| 15 | 真实 MySQL 逐条比对验证 | 完成 | `AUDIT_MYSQL_PASSWORD=... bash test-script/test-mysql.sh`：FullScenarioTest/AuditIntegrationTest/RealMysqlRowVerificationTest 通过；mysql 客户端 15 项逐列检查全部 OK（4 行、DB×3+METHOD×1、schema version 2/2/2/1、UPDATE/INSERT/DELETE 原值新值、target_key_json、未变更列不出现） |
| 16 | 真实 ES7/ES8 逐条比对验证 | 完成 | `bash test-script/test-es.sh` 对 127.0.0.1:9200(7.17.24) 与 127.0.0.1:9201(8.3.3) 均通过；集成测试逐字段断言 eventId/title/targetType/contentSchemaVersion/targetKeyJson(flattened)/contentJson(original/update) 与清理 |
| 17 | 全量回归 + 对照设计文档遗漏审查 | 完成 | `AUDIT_MYSQL_PASSWORD=... bash test-script/run-all.sh` 22 个脚本全 PASS；逐项核对设计 6.5/7.3/7.4/7.5/7.6/7.8/8.x/10，缺 item、primaryKey 冲突、未知 collect 键、maxRows/超限、事务状态、ES flatten 等均有实现与测试 |
| 18 | 文档更新 README/design.md | 完成 | README 重写为 2.0（METHOD/DB、target_key_json、maxRows、AuditExecutor、MySQL/ES 验证）；design.md 重写为 2.0 架构；MIGRATION.md 顶部加入 2.0 非兼容说明；删除 dbLog/maskColumns/before-after 旧用法描述 |
| 19 | git commit + push + deploy + 10 分钟后阿里云拉取验证 | 完成 | commit `478728c` 已推送 gitee 与 github（github SSH 22 端口被网络关闭，改走 `ssh.github.com:443`）；`deploy.sh` 发布成功：Central deployment `11a6234c-c39a-427d-ac59-ddfd7d046621` 已校验并自动发布；10 分钟后验证阿里云：11 个发布模块的 pom/jar/sources/javadoc/pom.asc 全部 200，隔离本地仓库 `mvn dependency:get`（core/config-annotation/autoconfigure/starter/starter3）全部 rc=0，jar sha1 与本地构建一致（core `00dd32b4...` 等）；`audit-log-demo` 按 `excludeArtifacts` 不发布属预期；阿里云部分路径首次 404 为 CDN 负缓存，过期后全部 200 |

## 计划外发现

- JSqlParser 4.6 对 `INSERT ... VALUES` 同时返回非空 `getSelect()`（Values 对象）且 `isUseValues()` 为 false，不能用 `getSelect()!=null` 判定 INSERT SELECT；已改为优先判断 VALUES 形态（`isUseValues/getItemsList/getValues`）。对应回归测试：`SqlSupportTest.parseReadsInsertValuesForm`。
- MyBatis 拦截器的 `TableAuditEngine` 注入测试发现：INSERT 事件此前全部缺失，根因即上述 4.6 判定问题，已修复并通过 26 个拦截器测试。

## 待确认事项

- 无（按指令自主决策；所有自主决策记录在下方）

## 自主决策记录

- 用户消息写“es6/7”，仓库当前只有 ES7 / ES8 两个存储模块，故真实 ES 验证覆盖 ES7 (127.0.0.1:9200) 与 ES8 (127.0.0.1:9201)。
- 2.0 不保留兼容层；旧字段/旧配置直接删除或 fail-fast。
- 表级规则超限时仅处理 fetchLimit=min(maxCap+1,10001) 行，用于判定超限并保留上限内记录，与原设计 7.5 一致。
- demo 纯 DB 示例拆分为两处：UserService（配置表 DB 规则）、OrderService+t_order（application.yml table-rules）；纯 METHOD 示例在 ScenarioService。
- DDL 中 `target_type` 去掉用户误写的 `DEFAULT 'METHOD/DB'`，改为无默认值并显式写入 METHOD/DB。

## 2.0.1（2026-12-15）

- 修复 2.0.0 重构 `SqlSupport` 时回退的 JSqlParser 5.x 运行时兼容：`Insert.getColumns()` 改为按名反射（5.2 返回类型由 `List` 变为 `ExpressionList`）；`UpdateSet` 表达式读取恢复 `getExpressions` / `getValues` 候选名（5.2 已改名 `getValues`，否则 SET 占位符偏移错算）。
- 新增 `-Pjsqlparser-5` 测试 profile：主代码按 4.6 编译，Surefire 运行期替换为 5.2；新增 `test-script/test-jsqlparser5.sh` 并纳入 `run-all.sh`。
- 版本号 2.0.0 → 2.0.1。

## 2.0.2（2026-12-15）

- 修复异步投递消费线程遇到 `Error` 会永久停止的问题：`consume()` 任务外层捕获 `Throwable` 并重启循环，`safeWriteBatch` / `handleFailure` 改为捕获 `Throwable`；新增 `storeErrorDoesNotStopConsumer`、`failureHandlerErrorDoesNotStopConsumer` 回归测试。
- ES7 客户端升级 `7.15.1 → 7.17.29`：适配 `XContentType` 包迁移到 `org.elasticsearch.xcontent`；真实 ES 7.17.29 集成测试通过。
- ES8 客户端升级 `8.3.3 → 8.19.26`：`RangeQuery` 适配为类型化联合 `longNumber(...)`；`ElasticsearchClient` 在 8.19 起实现 `Closeable`，自动配置 Bean 设置 `destroyMethod = ""`，避免容器关闭时连带关闭宿主 `RestClient`；真实 ES 8.19.26 集成测试通过。
- `test-script/docker-es.sh` 默认镜像与测试桩版本号同步为 7.17.29 / 8.19.26；`bash test-script/test-es.sh` 对两个真实集群均通过。
- 版本号 2.0.1 → 2.0.2。
- 已发布：commit `1f01f66` 推送 gitee/github；Maven Central deployment `88228090-4085-4236-b12a-fe08545a7c09` 已校验并自动发布；20 分钟后阿里云验证：11 个发布模块 pom/jar/sources/javadoc/pom.asc/jar.asc 全部 200，隔离仓库 `dependency:get` 全部 rc=0，JAR SHA1 与本地构建一致且 GPG 验签通过（首次部分 `jar.asc` 404 为 CDN 负缓存，过期后恢复）。

## 2.0.3（2026-12-15）

- 修复 `docs/20261215-code-review.md` 确认的 7 条 important 与 3 条 nit 正确性问题：
  - `SqlSupport`：支持 `@Param` 嵌套属性解析、保留表 schema/别名（`tableRef`）、解析 UPDATE 主键 SET 占位符偏移与字面量；
  - `MybatisDbChangeInterceptor`：基于 `proceed()` 返回值/受影响行数修正 INSERT 映射、INSERT IGNORE 仅记录实际插入行、UPDATE/DELETE 真实总行数（含改变 WHERE 列与主键更新回查）；
  - `TableAuditEngine`：以 `hitCap` 精确判断配额阻断，避免仅被 condition 过滤的行误发超限事件；
  - `SnapshotManager`：canonical hash 纳入 rule/item revision，revision 变更触发快照重建；
  - `AsyncAuditDispatcher`：BLOCK 定时入队与 shutdown POISON 入队移出共享锁，避免并发阻塞串行；
  - `RuleMatcher`/`DbRuleMatcher`：旧快照求值结果不再清理新快照的候选缓存；
  - `CollectEngine`：collector 参数按顶层逗号切分，支持嵌套调用与字符串内逗号；
  - `AuditAdvisorAutoConfiguration`：移除强制 `proxyTargetClass=true` 的 `@EnableAspectJAutoProxy`。
- 测试与真实环境验证：
  - 新增 `RealMysqlEdgeVerificationTest`、`EdgeMapper`、`EdgeUserForm` 与 `test-script/test-real-mysql-edge.sh`，真实 MySQL 8.0.40 逐条核对 10 条边缘场景记录通过；
  - 增强 ES7/ES8 真实集成测试：逐字段比对、`targetKeyJson` flattened 查询、事件覆盖与清理行为；`test-es.sh` 双集群通过；
  - `mvn -o clean test` 全模块通过；`test-jsqlparser5.sh` 通过；`AUDIT_MYSQL_PASSWORD=123456 bash test-script/run-all.sh` 24 个脚本全部 PASS。
- 设计文档复核：补充“十三、2.0.3 实现复核补充”（schema/alias 表名匹配、hitCap 超限语义）。
- 版本号 2.0.2 → 2.0.3。
