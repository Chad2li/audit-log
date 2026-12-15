package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.match.DbRuleCandidate;
import io.github.chad2li.audit.core.match.DbRuleMatcher;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 表级（DB）审计引擎：匹配表规则、生成执行计划、逐行求后置条件、构建事件、
 * 处理 maxRows 超限保留与单条超限记录，并共享投递策略。
 */
public class TableAuditEngine {
    private static final Logger log = LoggerFactory.getLogger(TableAuditEngine.class);
    private static final int TENANT_ID_MAX = 64;
    private static final int CODE_MAX = 64;
    private static final int RULE_CODE_MAX = 128;
    private static final int MODULE_MAX = 64;
    private static final int TITLE_MAX = 512;
    private static final int CONTENT_MAX = 4096;
    private static final int OPERATOR_ID_MAX = 64;
    private static final int OPERATOR_NAME_MAX = 128;
    private static final int TRACE_ID_MAX = 64;
    private static final int REQUEST_ID_MAX = 64;
    private static final int IP_MAX = 64;
    private static final int MAX_FETCH_ROWS = DbLogTableConfig.MAX_ROWS + 1;

    private final SnapshotManager snapshots;
    private final DbRuleMatcher matcher;
    private final SpelSandbox sandbox;
    private final RenderEngine renderEngine;
    private final AuditContextProvider contextProvider;
    private final AuditEventPublisher publisher;
    private final AuditMetrics metrics;
    private volatile CompiledSnapshot lastSnapshot;

    public TableAuditEngine(SnapshotManager snapshots, DbRuleMatcher matcher, SpelSandbox sandbox,
                            RenderEngine renderEngine, AuditContextProvider contextProvider,
                            AuditEventPublisher publisher, AuditMetrics metrics) {
        this.snapshots = snapshots;
        this.matcher = matcher;
        this.sandbox = sandbox;
        this.renderEngine = renderEngine;
        this.contextProvider = contextProvider;
        this.publisher = publisher;
        this.metrics = metrics;
    }

    /** 当前快照是否存在启用的 DB 规则；为 false 时 MyBatis 拦截器不解析 SQL。 */
    public boolean isActive() {
        CompiledSnapshot snapshot = snapshots.current();
        return snapshot != null && snapshot.hasEnabledDbRules();
    }

    public DbPlan plan(String table, String operation) {
        CompiledSnapshot snapshot = snapshot();
        AuditSubject subject = subject();
        List<DbRuleCandidate> candidates = matcher.candidates(
                snapshot, subject.getTenantId(), table, operation);
        if (candidates.isEmpty()) {
            return null;
        }
        count("audit.db.statement.candidates");
        String primaryKey = candidates.get(0).collectConfig().getPrimaryKey();
        int maxCap = 0;
        for (DbRuleCandidate candidate : candidates) {
            maxCap = Math.max(maxCap, candidate.maxRows());
        }
        int fetchLimit = Math.min(maxCap + 1, MAX_FETCH_ROWS);
        DbLogTableConfig tableConfig = new DbLogTableConfig(primaryKey, maxCap);
        return new DbPlan(subject, table, operation, candidates, primaryKey,
                tableConfig, maxCap, fetchLimit);
    }

    public void publish(DbPlan plan, List<DbRowChange> rows, int totalRowCount, long startMillis) {
        if (plan == null) {
            return;
        }
        List<DbRowChange> changes = rows == null ? Collections.<DbRowChange>emptyList() : rows;
        int total = Math.max(totalRowCount, changes.size());
        List<DbRuleCandidate> candidates = plan.getCandidates();
        int[] recorded = new int[candidates.size()];
        boolean[] hitCap = new boolean[candidates.size()];
        List<AuditEvent> events = new ArrayList<AuditEvent>();

        for (DbRowChange row : changes) {
            boolean considered = false;
            boolean emitted = false;
            for (int i = 0; i < candidates.size(); i++) {
                DbRuleCandidate candidate = candidates.get(i);
                if (recorded[i] >= candidate.maxRows()) {
                    hitCap[i] = true;
                    continue;
                }
                considered = true;
                if (passCondition(candidate.dbConfig().getCondition(), plan, row)) {
                    AuditEvent event = buildRowEvent(plan, candidate, row, startMillis);
                    if (event != null) {
                        events.add(event);
                    }
                    recorded[i]++;
                    count("audit.db.row.emitted");
                    emitted = true;
                    break;
                }
            }
            if (!emitted && considered) {
                count("audit.db.row.filtered");
            }
        }

        for (int i = 0; i < candidates.size(); i++) {
            DbRuleCandidate candidate = candidates.get(i);
            // 只有确实有行因配额被跳过时才判定截断；条件过滤或未变化行不触发超限事件。
            if (hitCap[i] && total > candidate.maxRows()) {
                AuditEvent event = buildOverflowEvent(plan, candidate, total, startMillis);
                if (event != null) {
                    events.add(event);
                    count("audit.db.truncated");
                }
            }
        }

        if (!events.isEmpty() && publisher != null) {
            try {
                publisher.publishAll(events);
            } catch (RuntimeException e) {
                count("audit.db.error");
                log.error("publish db audit events failed, table={}, operation={}, events={}",
                        plan.getTable(), plan.getOperation(), events.size(), e);
            }
        }
    }

    public void recordSkipped() {
        count("audit.db.skipped");
    }

    public void recordMissing() {
        count("audit.db.row.missing");
    }

    public void recordError() {
        count("audit.db.error");
    }

    private boolean passCondition(String expression, DbPlan plan, DbRowChange row) {
        if (expression == null || expression.trim().isEmpty()) {
            return true;
        }
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("original", row.getOriginal());
        vars.put("update", row.getUpdated());
        vars.put("changed", row.getChanged());
        vars.put("table", plan.getTable());
        vars.put("operation", plan.getOperation());
        vars.put("ctx", subjectMap(plan.getSubject()));
        try {
            return Boolean.TRUE.equals(sandbox.evaluate(expression, vars, Boolean.class));
        } catch (RuntimeException e) {
            count("audit.spel.error");
            return false;
        }
    }

    private AuditEvent buildRowEvent(DbPlan plan, DbRuleCandidate candidate,
                                     DbRowChange row, long startMillis) {
        try {
            DbCollectConfig config = candidate.collectConfig();
            Map<String, Object> contentJson = new LinkedHashMap<String, Object>();
            contentJson.put("table", plan.getTable());
            contentJson.put("operation", plan.getOperation());
            Map<String, Object> original = DbRuleConfig.INSERT.equals(plan.getOperation())
                    ? new LinkedHashMap<String, Object>()
                    : filterColumns(row.getOriginal(), config);
            contentJson.put("original", original);
            Map<String, Object> update;
            if (DbRuleConfig.DELETE.equals(plan.getOperation())) {
                update = new LinkedHashMap<String, Object>();
            } else if (DbRuleConfig.INSERT.equals(plan.getOperation())) {
                update = filterColumns(row.getUpdated(), config);
            } else {
                update = filterColumns(row.getChanged(), config);
            }
            contentJson.put("update", update);

            Map<String, Object> latest = DbRuleConfig.DELETE.equals(plan.getOperation())
                    ? row.getOriginal() : row.getUpdated();
            Map<String, Object> targetKeys = extractTargetKeys(latest, config);
            return buildEvent(candidate.item(), candidate.rule(), plan.getSubject(),
                    contentJson, targetKeys, startMillis);
        } catch (RuntimeException e) {
            count("audit.db.error");
            log.warn("build db audit event failed, table={}", plan.getTable(), e);
            return null;
        }
    }

    private AuditEvent buildOverflowEvent(DbPlan plan, DbRuleCandidate candidate,
                                          int totalRowCount, long startMillis) {
        try {
            Map<String, Object> contentJson = new LinkedHashMap<String, Object>();
            contentJson.put("table", plan.getTable());
            contentJson.put("operation", plan.getOperation());
            contentJson.put("truncated", Boolean.TRUE);
            contentJson.put("rowCount", Integer.valueOf(totalRowCount));
            contentJson.put("recordedRows", Integer.valueOf(candidate.maxRows()));
            return buildEvent(candidate.item(), candidate.rule(), plan.getSubject(),
                    contentJson, new LinkedHashMap<String, Object>(), startMillis);
        } catch (RuntimeException e) {
            count("audit.db.error");
            log.warn("build db overflow event failed, table={}", plan.getTable(), e);
            return null;
        }
    }

    private AuditEvent buildEvent(AuditItem item, io.github.chad2li.audit.core.model.AuditRule rule,
                                  AuditSubject subject, Map<String, Object> contentJson,
                                  Map<String, Object> targetKeys, long startMillis) {
        AuditEvent event = new AuditEvent();
        event.setTenantId(nonNull(trim(subject.getTenantId(), TENANT_ID_MAX)));
        event.setItemId(item.getId());
        event.setRuleId(rule.getId());
        event.setItemCode(nonNull(trim(item.getItemCode(), CODE_MAX)));
        event.setRuleCode(nonNull(trim(rule.getRuleCode(), RULE_CODE_MAX)));
        event.setModule(nonNull(trim(item.getModule(), MODULE_MAX)));
        event.setTargetType(AuditEvent.TARGET_TYPE_DB);
        event.setTitle(trim(renderEngine.renderForDb(item.getTitleSpel(), contentJson, subject), TITLE_MAX));
        event.setContent(trim(renderEngine.renderForDb(item.getContentSpel(), contentJson, subject), CONTENT_MAX));
        event.setContentJson(contentJson);
        event.setContentSchemaVersion(2);
        event.setStatus(AuditEvent.Status.SUCCESS);
        event.setOperatorId(trim(subject.getOperatorId(), OPERATOR_ID_MAX));
        event.setOperatorName(trim(subject.getOperatorName(), OPERATOR_NAME_MAX));
        event.setTraceId(trim(subject.getTraceId(), TRACE_ID_MAX));
        event.setRequestId(trim(subject.getRequestId(), REQUEST_ID_MAX));
        event.setIp(trim(subject.getIp(), IP_MAX));
        event.setTargetKeyJson(targetKeys);
        event.setCostMs(Integer.valueOf((int) Math.min(Integer.MAX_VALUE,
                System.currentTimeMillis() - startMillis)));
        event.setRuleRevision(Long.valueOf(rule.getRevision()));
        event.setItemRevision(Long.valueOf(item.getRevision()));
        countTagged("audit.event.total",
                "tenant", nonNull(event.getTenantId()),
                "rule", nonNull(event.getRuleCode()),
                "type", AuditEvent.TARGET_TYPE_DB);
        return event;
    }

    private Map<String, Object> filterColumns(Map<String, Object> row, DbCollectConfig config) {
        Map<String, Object> filtered = new LinkedHashMap<String, Object>();
        if (row == null) {
            return filtered;
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (config.includes(entry.getKey())) {
                filtered.put(entry.getKey(), entry.getValue());
            }
        }
        return filtered;
    }

    private Map<String, Object> extractTargetKeys(Map<String, Object> latest, DbCollectConfig config) {
        Map<String, Object> keys = new LinkedHashMap<String, Object>();
        if (latest == null) {
            return keys;
        }
        for (String key : config.getTargetKeys()) {
            if (latest.containsKey(key)) {
                Object value = latest.get(key);
                if (value != null) {
                    keys.put(key, value);
                }
            }
        }
        return keys;
    }

    private Map<String, Object> subjectMap(AuditSubject subject) {
        Map<String, Object> map = new HashMap<String, Object>();
        if (subject == null) {
            return map;
        }
        map.put("tenantId", subject.getTenantId());
        map.put("operatorId", subject.getOperatorId());
        map.put("operatorName", subject.getOperatorName());
        map.put("traceId", subject.getTraceId());
        map.put("requestId", subject.getRequestId());
        map.put("ip", subject.getIp());
        map.put("userAgent", subject.getUserAgent());
        if (subject.getAttributes() != null) {
            map.putAll(subject.getAttributes());
        }
        return map;
    }

    private CompiledSnapshot snapshot() {
        CompiledSnapshot snapshot = snapshots.current();
        if (snapshot != lastSnapshot) {
            synchronized (this) {
                if (snapshot != lastSnapshot) {
                    lastSnapshot = snapshot;
                    sandbox.clearCache();
                }
            }
        }
        return snapshot;
    }

    private AuditSubject subject() {
        if (contextProvider == null) {
            return new AuditSubject();
        }
        AuditSubject subject = contextProvider.current();
        return subject == null ? new AuditSubject() : subject;
    }

    private String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String nonNull(String value) {
        return value == null ? "" : value;
    }

    private void count(String name) {
        if (metrics == null) {
            return;
        }
        try {
            metrics.increment(name);
        } catch (RuntimeException e) {
            log.warn("audit metrics increment failed, name={}", name, e);
        }
    }

    private void countTagged(String name, String... keyValues) {
        if (metrics == null) {
            return;
        }
        try {
            Map<String, String> tags = new HashMap<String, String>();
            for (int i = 0; i + 1 < keyValues.length; i += 2) {
                tags.put(keyValues[i], keyValues[i + 1]);
            }
            metrics.increment(name, Collections.unmodifiableMap(tags));
        } catch (RuntimeException e) {
            log.warn("audit metrics increment failed, name={}", name, e);
        }
    }
}
