package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.match.SelectedRule;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditInterceptor;
import io.github.chad2li.audit.core.spi.AuditInvocation;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.DbChangeSource;
import io.github.chad2li.audit.core.spi.DbChanges;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;
import io.github.chad2li.audit.core.spel.AuditSpelException;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AuditEngine implements AuditInterceptor {
    private static final Logger log = LoggerFactory.getLogger(AuditEngine.class);
    private static final int TENANT_ID_MAX = 64;
    private static final int CODE_MAX = 64;
    private static final int RULE_CODE_MAX = 128;
    private static final int MODULE_MAX = 64;
    private static final int TITLE_MAX = 512;
    private static final int CONTENT_MAX = 4096;
    private static final int ERROR_TYPE_MAX = 128;
    private static final int ERROR_MSG_MAX = 1024;
    private static final int OPERATOR_ID_MAX = 64;
    private static final int OPERATOR_NAME_MAX = 128;
    private static final int TRACE_ID_MAX = 64;
    private static final int REQUEST_ID_MAX = 64;
    private static final int IP_MAX = 64;
    private static final int TARGET_KEY_MAX = 256;

    private final SnapshotManager snapshots;
    private final RuleMatcher matcher;
    private final SpelSandbox sandbox;
    private final CollectEngine collectEngine;
    private final RenderEngine renderEngine;
    private final AuditContextProvider contextProvider;
    private final DbChangeSource dbChangeSource;
    private final AuditDispatcher dispatcher;
    private final DeliveryPolicy deliveryPolicy;
    private final AuditMetrics metrics;
    private volatile CompiledSnapshot lastSnapshot;

    public AuditEngine(SnapshotManager snapshots, RuleMatcher matcher, SpelSandbox sandbox,
                       CollectEngine collectEngine, RenderEngine renderEngine,
                       AuditContextProvider contextProvider, DbChangeSource dbChangeSource,
                       AuditDispatcher dispatcher, DeliveryPolicy deliveryPolicy, AuditMetrics metrics) {
        this.snapshots = snapshots;
        this.matcher = matcher;
        this.sandbox = sandbox;
        this.collectEngine = collectEngine;
        this.renderEngine = renderEngine;
        this.contextProvider = contextProvider;
        this.dbChangeSource = dbChangeSource;
        this.dispatcher = dispatcher;
        this.deliveryPolicy = deliveryPolicy == null ? DeliveryPolicy.ALWAYS : deliveryPolicy;
        this.metrics = metrics;
    }

    @Override
    public Object intercept(AuditInvocation invocation) throws Throwable {
        long start = System.currentTimeMillis();
        MethodInfo method = invocation.method();
        AuditSubject subject = subject();
        CompiledSnapshot snapshot = snapshot();
        List<SelectedRule> candidates = matcher.candidates(snapshot, subject.getTenantId(), method);
        if (candidates.isEmpty()) {
            return invocation.proceed();
        }

        SelectedRule target = select(candidates, invocation, subject);
        if (target == null) {
            count("audit.match.none");
            return invocation.proceed();
        }

        Map<String, DbLogTableConfig> tableConfigs =
                collectEngine.dbLogTableConfigs(target.rule().getCollectJson());
        boolean dbEnabled = false;
        if (dbChangeSource != null && !tableConfigs.isEmpty()) {
            try {
                dbEnabled = dbChangeSource.supports(method);
                if (dbEnabled) {
                    dbChangeSource.begin(method, tableConfigs);
                }
            } catch (RuntimeException e) {
                dbEnabled = false;
                count("audit.db.change.error");
                log.warn("begin db change capture failed, method={}", method, e);
            }
        }

        Object result = null;
        Throwable error = null;
        try {
            result = invocation.proceed();
        } catch (Throwable t) {
            error = t;
        }

        DbChanges changes = null;
        if (dbEnabled) {
            try {
                changes = dbChangeSource.drain(method);
            } catch (RuntimeException e) {
                count("audit.db.change.error");
                log.warn("drain db change capture failed, method={}", method, e);
            }
        }
        if (changes == null) {
            changes = new DbChanges();
        }
        AuditEvent event = build(target, invocation, subject, result, error, changes, tableConfigs, start);
        if (event != null) {
            try {
                deliver(event);
            } catch (RuntimeException e) {
                count("audit.deliver.error");
                log.error("deliver audit event failed, event={}", event.getEventId(), e);
            }
        }
        if (error != null) {
            throw error;
        }
        return result;
    }

    private SelectedRule select(List<SelectedRule> candidates, AuditInvocation invocation, AuditSubject subject) {
        for (SelectedRule candidate : candidates) {
            BeforeContext context = new BeforeContext();
            context.setArgs(invocation.args());
            context.setSubject(subject);
            context.setMethod(invocation.method());
            if (passBefore(candidate.rule().getConditionSpelBefore(), context)) {
                return candidate;
            }
            count("audit.before.filtered");
        }
        return null;
    }

    private boolean passBefore(String expression, BeforeContext context) {
        if (expression == null || expression.trim().isEmpty()) {
            return true;
        }
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("args", context.getArgs());
        vars.put("ctx", subjectMap(context.getSubject()));
        vars.put("method", context.getMethod());
        try {
            return Boolean.TRUE.equals(sandbox.evaluate(expression, vars, Boolean.class));
        } catch (AuditSpelException e) {
            count("audit.spel.error");
            return false;
        }
    }

    private AuditEvent build(SelectedRule target, AuditInvocation invocation, AuditSubject subject,
                             Object result, Throwable error, DbChanges changes,
                             Map<String, DbLogTableConfig> tableConfigs, long start) {
        try {
            CollectContext collectContext = new CollectContext();
            collectContext.setArgs(invocation.args());
            collectContext.setResult(result);
            collectContext.setError(error);
            collectContext.setSubject(subject);
            collectContext.setDbChanges(changes);
            collectContext.setMethod(invocation.method());
            Map<String, Object> content = collectEngine.collect(target.rule().getCollectJson(), collectContext);

            if (!passAfter(target.rule().getConditionSpelAfter(), result, error, content, subject, invocation.method())) {
                return null;
            }

            RenderContext renderContext = new RenderContext();
            renderContext.setCollect(content);
            renderContext.setSubject(subject);
            renderContext.setArgs(invocation.args());
            renderContext.setResult(result);
            renderContext.setMethod(invocation.method());

            AuditEvent event = new AuditEvent();
            event.setTenantId(nonNull(trim(subject.getTenantId(), TENANT_ID_MAX)));
            event.setItemId(target.item().getId());
            event.setRuleId(target.rule().getId());
            event.setItemCode(nonNull(trim(target.item().getItemCode(), CODE_MAX)));
            event.setRuleCode(nonNull(trim(target.rule().getRuleCode(), RULE_CODE_MAX)));
            event.setModule(nonNull(trim(target.item().getModule(), MODULE_MAX)));
            event.setTitle(trim(renderEngine.render(target.item().getTitleSpel(), renderContext), TITLE_MAX));
            event.setContent(trim(renderEngine.render(target.item().getContentSpel(), renderContext), CONTENT_MAX));
            event.setContentJson(content);
            event.setStatus(error == null ? AuditEvent.Status.SUCCESS : AuditEvent.Status.FAILED);
            if (error != null) {
                event.setErrorType(trim(error.getClass().getName(), ERROR_TYPE_MAX));
                event.setErrorMsg(trim(error.getMessage(), ERROR_MSG_MAX));
            }
            event.setOperatorId(trim(subject.getOperatorId(), OPERATOR_ID_MAX));
            event.setOperatorName(trim(subject.getOperatorName(), OPERATOR_NAME_MAX));
            event.setTraceId(trim(subject.getTraceId(), TRACE_ID_MAX));
            event.setRequestId(trim(subject.getRequestId(), REQUEST_ID_MAX));
            event.setIp(trim(subject.getIp(), IP_MAX));
            event.setCostMs(Integer.valueOf((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start)));
            event.setRuleRevision(Long.valueOf(target.rule().getRevision()));
            event.setItemRevision(Long.valueOf(target.item().getRevision()));
            event.setTargetKey(trim(targetKey(changes, tableConfigs), TARGET_KEY_MAX));
            countTagged("audit.event.total",
                    "tenant", nonNull(event.getTenantId()),
                    "rule", nonNull(event.getRuleCode()));
            return event;
        } catch (RuntimeException e) {
            count("audit.render.error");
            log.warn("build audit event failed", e);
            return null;
        }
    }

    private boolean passAfter(String expression, Object result, Throwable error, Map<String, Object> content,
                              AuditSubject subject, MethodInfo method) {
        if (expression == null || expression.trim().isEmpty()) {
            return true;
        }
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("result", result);
        vars.put("error", error);
        vars.put("content_json", content);
        vars.put("ctx", subjectMap(subject));
        vars.put("method", method);
        try {
            return Boolean.TRUE.equals(sandbox.evaluate(expression, vars, Boolean.class));
        } catch (AuditSpelException e) {
            count("audit.spel.error");
            return false;
        }
    }

    private void deliver(final AuditEvent event) {
        if (dispatcher == null) {
            return;
        }
        if (deliveryPolicy == DeliveryPolicy.IMMEDIATE || !TransactionSynchronizationManager.isSynchronizationActive()) {
            dispatcher.dispatch(event);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                if (deliveryPolicy == DeliveryPolicy.ON_COMMIT) {
                    dispatcher.dispatch(event);
                }
            }

            @Override
            public void afterCompletion(int status) {
                if (deliveryPolicy == DeliveryPolicy.ALWAYS) {
                    if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                        event.setStatus(AuditEvent.Status.ROLLED_BACK);
                    }
                    dispatcher.dispatch(event);
                }
            }
        });
    }

    private CompiledSnapshot snapshot() {
        CompiledSnapshot snapshot = snapshots.current();
        if (snapshot != lastSnapshot) {
            synchronized (this) {
                if (snapshot != lastSnapshot) {
                    lastSnapshot = snapshot;
                    // 快照切换后旧的 SpEL 表达式缓存不再有意义，整体清空以限制增长。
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

    private String targetKey(DbChanges changes, Map<String, DbLogTableConfig> tableConfigs) {
        if (changes == null) {
            return null;
        }
        for (Map.Entry<String, List<DbChanges.RowDiff>> entry : changes.getTables().entrySet()) {
            List<DbChanges.RowDiff> rows = entry.getValue();
            if (rows.isEmpty()) {
                continue;
            }
            DbLogTableConfig config = tableConfigs == null ? null : tableConfigs.get(entry.getKey());
            String primaryKey = config == null ? "id" : config.getPrimaryKey();
            DbChanges.RowDiff row = rows.get(0);
            Object id = row.getOriginal().get(primaryKey);
            if (id == null) {
                id = row.getUpdate().get(primaryKey);
            }
            return id == null ? null : String.valueOf(id);
        }
        return null;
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
            metrics.increment(name, java.util.Collections.unmodifiableMap(tags));
        } catch (RuntimeException e) {
            log.warn("audit metrics increment failed, name={}", name, e);
        }
    }
}
