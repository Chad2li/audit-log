# 审计日志 2.0.4 架构重构与验证进度（2026-12-15）

- 参考：`docs/20261215-code-review.md`、`docs/superpowers/specs/2026-12-14-table-audit-2.0-design.md`
- 目标：完成 10 项正确性修复后进行架构/可重构项全部收口，版本 2.0.4；真实 MySQL（127.0.0.1:13306）与真实 ES7/ES8 逐条比对、完整回归、设计文档遗漏复审、发布并验证阿里云拉取。
- 约束：Java 8；测试脚本放 `test-script` 且模块化可复用；真实环境不可用时跳过并记录。

## 任务状态

| # | 任务 | 状态 | 证据/备注 |
|---|------|------|-----------|
| 1 | 基线确认与进度文档 | 已完成| 基线已确认；版本将统一升级到 2.0.4|
| 2 | 架构高1：快照编译/合并/租户视图/规范化管线统一 | 已完成| `SnapshotCompiler` 统一 stableId/revision/canonical/merge/validate/tenant 视图；两配置源与 `SnapshotManager` 接入|
| 3 | 架构高2：METHOD 热路径缓存、collect 配置预编译、共享引擎支撑、SpEL 快照失效下沉 | 已完成| `MethodInfo` 有界缓存、`CompiledCollectConfig` 预编译、`EngineSupport` 共享、`SpelSandbox` 版本化缓存清理|
| 4 | 架构高3：公开存储 Provider SPI、按 id 绑定 store/cleaner、ES 公共构建/索引生命周期、Cleaner 调度与 truncated 语义 | 已完成| 公开 `AuditStorageProvider`/`CleanupPolicy`/`AuditCleanupScheduler`；按 provider id 绑定；`EsRestClients`/`EsIndexLifecycle` 共用；truncated 语义|
| 5 | 架构高4：JSqlParser 5.x 与真实 MySQL/ES 验证门禁 | 已完成 | 新增/更新 `test-script/lib.sh` 模块化脚本与 `.github/workflows/ci.yml`（JSqlParser 4.6/5.x 矩阵 + 真实 MySQL 8 + ES7/8，`AUDIT_REQUIRE_REAL=1`）；`test-jsqlparser5.sh`、`run-all.sh` 全通过 |
| 6 | 架构中1：配置源模型/解析/稳定 ID 去重 | 已完成| 配置源改用 `SnapshotCompiler` 与 `RuleConfigParser.buildDb*`/`RuleConfigWriter`|
| 7 | 架构中2：SpEL 函数与 collector 统一注册调用、注册表冻结/原子重载 | 已完成| SpEL 函数快照原子替换、动态 `SpelDynamicFunction` 统一 collector 调用、缓存复用|
| 8 | 架构中3：刷新生命周期编排（单飞/版本/钩子/指标） | 已完成| `SnapshotRefresher` 单飞刷新/钩子隔离/指标接入；已提供可注入 Bean 与 `audit.refresh-interval-millis` 定时触发器，新增 `AuditSnapshotRefreshWiringTest`|
| 9 | 架构中4：注解扫描与 AOP 包匹配统一 | 已完成| `AuditPackages` 统一包边界匹配，注解扫描与 AspectJ 切点共用|
| 10 | 架构中5：插件自动配置拆分与依赖 optional/条件化 | 已完成| 自动配置拆入各模块（config-annotation/config-db/storage-db/storage-es/intercept-mybatis），autoconfigure 去除插件主依赖并保留缺模块提示|
| 11 | 架构中6：ES 异常契约与清理结果语义收口 | 已完成| ES7/8 统一包装异常并校验失败/超时/冲突；ES cleaner 不计空轮、冲突标记 truncated；`CleanResult.truncated` 生效|
| 12 | 架构低1：移除死代码与残留（BeforeContext/AfterContext/旧 overload 等） | 已完成| 删除 `BeforeContext`/`AfterContext` 与旧 collector overload，清理相关残留|
| 13 | 架构低2：测试夹具/确定性替换 sleep 与内部计数断言 | 已完成 | 新增 `EngineTestSupport` 共享夹具；`AsyncAuditDispatcherTest` 以 `CountDownLatch` 替换固定 sleep |
| 14 | 架构低3：test-script 公共 lib.sh 抽取 | 已完成 | `test-script/lib.sh` 统一环境探测、Maven 调用、断言与 MySQL 辅助；全部脚本已迁移 |
| 15 | 架构低4：core Spring 适配层依赖边界（拆分或文档明确） | 已完成| 新增 core 三个 `package-info.java` 边界说明，并在 `docs/MIGRATION.md` 汇总|
| 16 | 完整单元/集成测试 + 真实 MySQL 逐条比对 + ES7/ES8 验证 | 已完成 | `mvn -o clean test` BUILD SUCCESS；`AUDIT_REQUIRE_REAL=1 AUDIT_MYSQL_PASSWORD=... run-all.sh` 24 个脚本全部 PASS；真实 MySQL 4 行/10 行逐条比对 PASS；真实 ES 7.17.29/8.19.26 集成测试 PASS |
| 17 | 设计文档遗漏复审与进度/README 更新 | 已完成 | 设计文档新增“十四、2.0.4 实现复核补充”；README 更新模块归属、刷新配置、测试/CI 与 ES flattened 边界；本进度文档更新 |
| 18 | git commit + push（gitee/github）+ deploy 2.0.4 | 已完成 | commit `4379ac8`；gitee main 已推送；github SSH 22 不通，改用 443 端口推送 `4379ac8` 成功；Central deploymentId `30da1f4c-6ea9-4e87-9233-e51d5760093c`，bundle 上传并校验通过、等待自动发布 |
| 19 | 10 分钟后阿里云拉取验证至成功 | 已完成 | Central 21:44:23 起 11 个模块全部 200；阿里云主制品 22:11 起可达、classifier 约 01:29 起同步完成。最终校验：阿里云 public 仓库 11 个模块 × 6 个制品共 66 个 HTTP 200；隔离仓库（`_remote.repositories` 确认 `>alimaven=`）`dependency:get` 全部 rc=0；jar/pom/sources/javadoc 的 SHA1 与本地构建一致；jar/pom/sources/javadoc 的 `.asc` GPG 校验全部 OK；结果 `fail=0`（日志 `/private/tmp/aliyun-verify-2.0.4-final.log`、`/private/tmp/verify_aliyun_204_classifiers.out`） |

## 计划外发现

- 2.0.3 发布后 Central 可见但截至 17:56 CST 阿里云仍未同步（404）；2.0.4 复现相同现象：deploy 完成于 21:29:35，Central 于 21:44:23 起 11 个模块全部可见，阿里云主制品到 22:11 才出现，sources/javadoc classifier 延迟到约 01:29（次日）才全部同步完成。10 分钟轮询窗口内全部 404 属阿里云同步延迟，不是发布失败；持续重试直至全部制品可拉取并校验通过。
- 设计文档 8.3 的 ES `targetKeyJson` 低版本 `object(enabled=false)` 回退未实现；当前真实 ES7 7.17.29 / ES8 8.19.26 均支持 `flattened` 并已实测检索，已在 README 作为已知限制记录。
- 阿里云校验脚本初版 classifier 文件名误拼接为 `-2.0.4.sources.jar`（应为 `-2.0.4-sources.jar`）导致假 404，修正后 66 个制品全部校验通过。

## 待确认事项

- 用户消息写“es6/7”，仓库仅有 ES7/ES8 存储模块，沿用既有决策：真实验证覆盖 ES7（9200）与 ES8（9201）。
- 无其他待确认事项；2.0.4 已发布并完成阿里云拉取验证。
