package io.github.chad2li.audit.core.match;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DB 表规则匹配器：按 (tenant, table, operation) 缓存候选，
 * 每个 item 取 priority 最小的规则，候选按 item.priority、item_code 排序。
 */
public class DbRuleMatcher {
    private static final int DEFAULT_CACHE_SIZE = 4096;

    private final int cacheSize;
    private final int defaultMaxRows;
    private final Map<CandidateKey, List<DbRuleCandidate>> candidateCache;
    private volatile CompiledSnapshot cachedSnapshot;

    public DbRuleMatcher() {
        this(DEFAULT_CACHE_SIZE, DbLogTableConfig.DEFAULT_MAX_ROWS);
    }

    public DbRuleMatcher(int cacheSize, int defaultMaxRows) {
        this.cacheSize = Math.max(0, cacheSize);
        this.defaultMaxRows = normalizeMaxRows(defaultMaxRows);
        this.candidateCache = new LinkedHashMap<CandidateKey, List<DbRuleCandidate>>(16, 0.75f, true);
    }

    public List<DbRuleCandidate> candidates(CompiledSnapshot snapshot, String tenantId,
                                            String table, String operation) {
        if (snapshot == null || table == null || operation == null) {
            return Collections.emptyList();
        }
        if (cacheSize == 0) {
            return evaluate(snapshot, tenantId, table, operation);
        }
        CandidateKey key = new CandidateKey(nullToEmpty(tenantId), table, operation);
        synchronized (candidateCache) {
            syncSnapshot(snapshot);
            List<DbRuleCandidate> cached = candidateCache.get(key);
            if (cached != null) {
                return cached;
            }
        }
        List<DbRuleCandidate> computed = evaluate(snapshot, tenantId, table, operation);
        List<DbRuleCandidate> immutable = Collections.unmodifiableList(computed);
        synchronized (candidateCache) {
            if (cachedSnapshot != snapshot) {
                // 计算期间快照已切换：结果属于旧快照，不写入新快照的缓存，也不回滚 cachedSnapshot。
                return immutable;
            }
            candidateCache.put(key, immutable);
            while (candidateCache.size() > cacheSize) {
                Object eldest = candidateCache.keySet().iterator().next();
                candidateCache.remove(eldest);
            }
        }
        return immutable;
    }

    private void syncSnapshot(CompiledSnapshot snapshot) {
        if (cachedSnapshot != snapshot) {
            candidateCache.clear();
            cachedSnapshot = snapshot;
        }
    }

    private List<DbRuleCandidate> evaluate(CompiledSnapshot snapshot, String tenantId,
                                           String table, String operation) {
        AuditSnapshot view = snapshot.forTenant(tenantId);
        Map<Long, DbRuleCandidate> bestPerItem = new LinkedHashMap<Long, DbRuleCandidate>();
        for (AuditRule rule : view.defaultRules()) {
            if (!rule.isEnabled() || rule.getItemId() == null) {
                continue;
            }
            if (rule.getTargetType() != AuditRule.TargetType.DB) {
                continue;
            }
            DbRuleConfig dbConfig = snapshot.dbConfig(rule);
            DbCollectConfig collect = snapshot.dbCollect(rule);
            if (dbConfig == null || collect == null) {
                continue;
            }
            if (!table.equals(dbConfig.getTable()) || !dbConfig.accepts(operation)) {
                continue;
            }
            AuditItem item = view.items().get(rule.getItemId());
            if (item == null || !item.isEnabled()) {
                continue;
            }
            int maxRows = collect.getMaxRows() == null ? defaultMaxRows : collect.getMaxRows();
            DbRuleCandidate candidate = new DbRuleCandidate(item, rule, dbConfig, collect,
                    normalizeMaxRows(maxRows));
            DbRuleCandidate current = bestPerItem.get(rule.getItemId());
            if (current == null || compareRule(rule, current.rule()) < 0) {
                bestPerItem.put(rule.getItemId(), candidate);
            }
        }
        List<DbRuleCandidate> result = new ArrayList<DbRuleCandidate>(bestPerItem.values());
        Collections.sort(result, new Comparator<DbRuleCandidate>() {
            @Override
            public int compare(DbRuleCandidate a, DbRuleCandidate b) {
                int p = Integer.compare(a.item().getPriority(), b.item().getPriority());
                if (p != 0) {
                    return p;
                }
                String ac = a.item().getItemCode() == null ? "" : a.item().getItemCode();
                String bc = b.item().getItemCode() == null ? "" : b.item().getItemCode();
                return ac.compareTo(bc);
            }
        });
        return result;
    }

    private int compareRule(AuditRule a, AuditRule b) {
        int p = Integer.compare(a.getPriority(), b.getPriority());
        if (p != 0) {
            return p;
        }
        String ac = a.getRuleCode() == null ? "" : a.getRuleCode();
        String bc = b.getRuleCode() == null ? "" : b.getRuleCode();
        return ac.compareTo(bc);
    }

    private static int normalizeMaxRows(int value) {
        if (value <= 0) {
            return DbLogTableConfig.DEFAULT_MAX_ROWS;
        }
        return Math.min(value, DbLogTableConfig.MAX_ROWS);
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static final class CandidateKey {
        private final String tenantId;
        private final String table;
        private final String operation;

        private CandidateKey(String tenantId, String table, String operation) {
            this.tenantId = tenantId;
            this.table = table;
            this.operation = operation;
        }

        @Override public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof CandidateKey)) {
                return false;
            }
            CandidateKey that = (CandidateKey) other;
            return tenantId.equals(that.tenantId)
                    && table.equals(that.table)
                    && operation.equals(that.operation);
        }

        @Override public int hashCode() {
            int result = tenantId.hashCode();
            result = 31 * result + table.hashCode();
            result = 31 * result + operation.hashCode();
            return result;
        }
    }
}
