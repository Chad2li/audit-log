# 审计日志 2.0.3 验证与修复进度（2026-12-15）

- 参考设计：`docs/superpowers/specs/2026-12-14-table-audit-2.0-design.md`、`docs/20261215-code-review.md`
- 目标：修复深度审查确认的正确性问题，使用真实 MySQL（127.0.0.1:13306 root/123456）与真实 ES7/ES8 完成逐条数据比对、完整集成测试、设计文档遗漏复审，并发布 2.0.3 到 Maven Central 后验证阿里云拉取。
- 约束：Java 8 字节码；测试脚本目录 `test-script`；真实实例不可用时 SKIP 并记录。

## 任务状态

| # | 任务 | 状态 | 证据/备注 |
|---|------|------|-----------|
| 1 | 基线确认、进度文档、启动真实 MySQL/ES 环境 | 完成 | 基线 `mvn -o test` EXIT=0；MySQL 8.0.40 @127.0.0.1:13306 可连接；ES7 7.17.29 @9200、ES8 8.19.26 @9201 启动就绪 |
| 2 | 修复 code review 7 条 important 正确性问题 | 完成 | SqlSupport 嵌套 @Param/别名与 schema/主键更新取值、MybatisDbChangeInterceptor proceed 受影响行数与过滤 INSERT IGNORE、TableAuditEngine hitCap、SnapshotManager revision 哈希、AsyncAuditDispatcher 锁外 BLOCK offer；新增回归测试通过 |
| 3 | 修复 3 条 nit 正确性问题 | 完成 | RuleMatcher/DbRuleMatcher 快照切换缓存保护、CollectEngine collector 参数顶层逗号解析、AuditAdvisorAutoConfiguration 移除 @EnableAspectJAutoProxy；均新增测试 |
| 4 | 补充单元/集成回归测试（真实 MySQL 逐条比对覆盖修复场景） | 完成 | 新增 `RealMysqlEdgeVerificationTest` + `EdgeMapper` + `test-script/test-real-mysql-edge.sh`，真实 MySQL 10 条边缘记录逐列比对通过 |
| 5 | 真实 MySQL 全场景逐条比对验证 | 完成 | `AUDIT_MYSQL_PASSWORD=123456 bash test-script/test-mysql.sh` 通过，4 条确定性记录 15 项 SQL 核对全 OK |
| 6 | 真实 ES7/ES8 数据逐条比对验证 | 完成 | 增强 Es7/Es8AuditClientIntegrationTest 全字段比对、flattened 查询、清理保留未过期事件；`bash test-script/test-es.sh` 通过 2 集群 |
| 7 | test-script 模块化脚本整理与 run-all 回归 | 完成 | 新增 test-real-mysql-edge.sh 并接入 run-all.sh；24 个脚本全部 PASS |
| 8 | 完整集成测试（mvn clean test + test-script） | 完成 | `mvn -o clean test` BUILD SUCCESS（13 模块）；`test-jsqlparser5.sh` PASS；`AUDIT_MYSQL_PASSWORD=123456 bash test-script/run-all.sh` 全部脚本 PASS |
| 9 | 对照设计文档遗漏复审 | 完成 | 核对 6.x 配置校验、7.x 运行时/指标、8.x DDL/ES mapping、10 测试策略；旧机制（dbLog/maskColumns/conditionBefore/After/DbChangeScope）无代码残留；设计文档补充“十三、2.0.3 实现复核补充”说明 schema/alias 匹配与 hitCap 超限语义 |
| 10 | README/PROGRESS/版本号更新（2.0.3） | 完成 | 全部 pom 与 README 版本更新为 2.0.3；PROGRESS-2.0.md 追加 2.0.3 记录 |
| 11 | git commit + push（gitee/github）+ deploy | 完成 | commit `33abb1e` 已推送 gitee/github main；`deploy.sh` BUILD SUCCESS，deploymentId `aa595661-c3b2-4e1c-9541-4ad35071b244` 已校验并自动发布 |
| 12 | 10 分钟后阿里云拉取验证至成功 | 进行中 | 已启动 `/private/tmp/wait_aliyun_203.sh`：sleep 600s 后轮询阿里云并校验 11 模块构件、dependency:get、SHA1、GPG |

## 计划外发现

- 多行 `INSERT IGNORE` 部分行被忽略时无法仅凭 JDBC 受影响行数判断哪一行被忽略；实现会按主键回查并比较插入值剔除明显未插入的行，仍无法判定时按受影响行数截断，并记录 warn 日志。
- 表别名/带 schema 的表名统一保存为 `ParsedSql.tableRef` 用于预查询/回查，规则匹配表名使用 fully-qualified 名称（无 schema 时仍为原表名）。
- `AsyncAuditDispatcher` 的共享锁仅保护状态检查与入队后校验，shutdown 的 POISON 入队移至锁外；并发 BLOCK 定时 offer 不再串行。

## 待确认事项

- 用户消息写“es6/7”，仓库仅有 ES7/ES8 存储模块，沿用既有决策：真实验证覆盖 ES7（9200）与 ES8（9201）。
