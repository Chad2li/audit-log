package io.github.chad2li.audit.core.match;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;

/** 一个 DB 规则候选：命中的 item + rule + 解析后的配置与生效 maxRows。 */
public class DbRuleCandidate {
    private final AuditItem item;
    private final AuditRule rule;
    private final DbRuleConfig dbConfig;
    private final DbCollectConfig collectConfig;
    private final int maxRows;

    public DbRuleCandidate(AuditItem item, AuditRule rule, DbRuleConfig dbConfig,
                           DbCollectConfig collectConfig, int maxRows) {
        this.item = item;
        this.rule = rule;
        this.dbConfig = dbConfig;
        this.collectConfig = collectConfig;
        this.maxRows = maxRows;
    }

    public AuditItem item() { return item; }
    public AuditRule rule() { return rule; }
    public DbRuleConfig dbConfig() { return dbConfig; }
    public DbCollectConfig collectConfig() { return collectConfig; }
    public int maxRows() { return maxRows; }
}
