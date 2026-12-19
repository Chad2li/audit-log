# 审计日志 2.1.0 ES 索引名策略进度（2026-12-19）

- 设计：`docs/superpowers/specs/2026-12-19-es-index-strategy-design.md`
- 计划：`docs/superpowers/plans/2026-12-19-es-index-strategy-plan.md`
- 目标：实现 ES 动态索引名模板、租户自动注入、模板/别名/ILM 托管、多索引清理；真实 MySQL（127.0.0.1:13306）与真实 ES7（9200）/ES8（9201）逐条比对；全量回归、设计文档遗漏复审、发布 2.1.0 并验证阿里云拉取。
- 约束：Java 8；`test-script` 模块化可复用；真实环境不可用时跳过并记录。

## 任务状态

| # | 任务 | 状态 | 证据/备注 |
|---|------|------|-----------|
| 1 | 命名策略与配置（storage-es） | 已完成 | `TemplateEsIndexNameStrategy`、`EsIndexNames`、`EsIndexNameStrategy`、`EsIndexNameContext`、`EsAuditProperties` ILM/TTL、`EsAuditMapping.loadMappings()`；模块测试 41 通过 |
| 2 | SPI 扩展、生命周期与写入 | 已完成 | `EsAuditClient` 6 个 default 方法；`EsIndexLifecycle` 动态引导/ILM/模板/别名/TTL/驱逐（保留旧构造）；`EsAuditStore` 分组与校验；自动配置接入策略与 retentionDays；测试 59 通过 |
| 3 | 清理多索引与 ILM no-op | 已完成 | `EsAuditCleaner` ILM 托管 no-op、动态 `abc-*`、静态 `abc`+`abc-*`、旧客户端降级；测试通过 |
| 4 | ES7 客户端管理方法 | 已完成 | `RestHighLevelEsAuditClient` 新增 ILM/模板/别名/设置/`_cat/indices` 列表；Stub 与管理测试全部通过 |
| 5 | ES8 客户端管理与 RestClient 回退 | 已完成 | `ElasticsearchJavaEsAuditClient` 新增管理方法与 transport 提取；自动配置缺 `RestClient` Bean 时回退/启动失败；es7/es8 单元测试通过 |
| 6 | 真实 ES 集成与脚本 | 待开始 | |
| 7 | 文档、版本 2.1.0 与全量回归 | 待开始 | |
| 8 | 发布与阿里云拉取验证 | 待开始 | |

## 计划外发现

- 设计文档 5.1 原写季度 token `Q` 输出 `Q1`~`Q4`，但 ES 索引名必须小写，`abc-2026Q4` 校验失败；已改为输出 `q1`~`q4` 并同步设计文档与测试。

## 待确认事项

- 用户消息写“es6/7”，仓库仅有 ES7/ES8 模块，沿用 2.0.4 决策：真实验证 ES7(9200) 与 ES8(9201)。
