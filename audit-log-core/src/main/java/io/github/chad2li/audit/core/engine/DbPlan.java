package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.match.DbRuleCandidate;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;

import java.util.Collections;
import java.util.List;

/** 一条命中 DB 规则的写语句执行计划。 */
public class DbPlan {
    private final AuditSubject subject;
    private final String table;
    private final String operation;
    private final List<DbRuleCandidate> candidates;
    private final String primaryKey;
    private final DbLogTableConfig tableConfig;
    private final int maxCap;
    private final int fetchLimit;

    public DbPlan(AuditSubject subject, String table, String operation,
                  List<DbRuleCandidate> candidates, String primaryKey,
                  DbLogTableConfig tableConfig, int maxCap, int fetchLimit) {
        this.subject = subject;
        this.table = table;
        this.operation = operation;
        this.candidates = Collections.unmodifiableList(candidates);
        this.primaryKey = primaryKey;
        this.tableConfig = tableConfig;
        this.maxCap = maxCap;
        this.fetchLimit = fetchLimit;
    }

    public AuditSubject getSubject() { return subject; }
    public String getTable() { return table; }
    public String getOperation() { return operation; }
    public List<DbRuleCandidate> getCandidates() { return candidates; }
    public String getPrimaryKey() { return primaryKey; }
    public DbLogTableConfig getTableConfig() { return tableConfig; }
    public int getMaxCap() { return maxCap; }
    public int getFetchLimit() { return fetchLimit; }
}
