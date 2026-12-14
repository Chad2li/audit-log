package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.config.RuleConfigParser;
import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.match.SelectedRule;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.model.MethodRuleConfig;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.AuditSpelException;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditInterceptor;
import io.github.chad2li.audit.core.spi.AuditInvocation;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * METHOD 规则引擎：先执行方法，再按候选顺序求执行后的单个 condition，
 * 第一条通过的产生 1 条日志并停止。
 */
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

    private final SnapshotManager snapshots;
    private final RuleMatcher matcher;
    private final SpelSandbox sandbox;
    private final CollectEngine collectEngine;
    private final RenderEngine renderEngine;
    private final AuditContextProvider contextProvider;
    private final AuditEventPublisher publisher;
    private final AuditMetrics metrics;
    private volatile CompiledSnapshot lastSnapshot;

    public AuditEngine(SnapshotManager snapshots, RuleMatcher matcher, SpelSandbox sandbox,
                       CollectEngine collectEngine, RenderEngine renderEngine,
                       AuditContextProvider contextProvider, AuditEventPublisher publisher,
                       AuditMetrics metrics) {
        this.snapshots = snapshots;
        this.matcher = matcher;
        this.sandbox = sandbox;
        this.collectEngine = collectEngine;
        this.renderEngine = renderEngine;
        this.contextProvider = contextProvider;
        this.publisher = publisher;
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

        Object result = null;
        Throwable error = null;
        try {
            result = invocation.proceed();
        } catch (Throwable t) {
            error = t;
        }

        SelectedRule target = null;
        for (SelectedRule candidate : candidates) {
            MethodRuleConfig config = methodConfig(snapshot, candidate.rule());
            if (passCondition(config == null ? null : config.getCondition(),
                    invocation, subject, result, error)) {
                target = candidate;
                break;
            }
            count("audit.condition.filtered");
        }
        if (target == null) {
            count("audit.match.none");
        } else {
            AuditEvent event = build(target, invocation, subject, result, error, start);
            if (event != null) {
                try {
                    if (publisher != null) {
                        publisher.publish(event);
                    }
                } catch (RuntimeException e) {
                    count("audit.deliver.error");
                    log.error("deliver audit event failed, event={}", event.getEventId(), e);
                }
            }
        }
        if (error != null) {
            throw error;
        }
        return result;
    }

    private MethodRuleConfig methodConfig(CompiledSnapshot snapshot, AuditRule rule) {
        if (snapshot != null) {
            MethodRuleConfig config = snapshot.methodConfig(rule);
            if (config != null) {
                return config;
            }
        }
        try {
            return RuleConfigParser.parseMethod(rule);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean passCondition(String expression, AuditInvocation invocation, AuditSubject subject,
                                  Object result, Throwable error) {
        if (expression == null || expression.trim().isEmpty()) {
            return true;
        }
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("args", invocation.args());
        vars.put("result", result);
        vars.put("error", error);
        vars.put("ctx", subjectMap(subject));
        vars.put("method", invocation.method());
        try {
            return Boolean.TRUE.equals(sandbox.evaluate(expression, vars, Boolean.class));
        } catch (AuditSpelException e) {
            count("audit.spel.error");
            return false;
        } catch (RuntimeException e) {
            count("audit.spel.error");
            return false;
        }
    }

    private AuditEvent build(SelectedRule target, AuditInvocation invocation, AuditSubject subject,
                             Object result, Throwable error, long start) {
        try {
            CollectContext collectContext = new CollectContext();
            collectContext.setArgs(invocation.args());
            collectContext.setResult(result);
            collectContext.setError(error);
            collectContext.setSubject(subject);
            collectContext.setMethod(invocation.method());
            Map<String, Object> content = collectEngine.collect(target.rule().getCollectJson(), collectContext);
            Map<String, Object> targetKeys = collectEngine.targetKeys(
                    target.rule().getCollectJson(), collectContext, content);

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
            event.setTargetType(AuditEvent.TARGET_TYPE_METHOD);
            event.setTitle(trim(renderEngine.render(target.item().getTitleSpel(), renderContext), TITLE_MAX));
            event.setContent(trim(renderEngine.render(target.item().getContentSpel(), renderContext), CONTENT_MAX));
            event.setContentJson(content);
            event.setContentSchemaVersion(1);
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
            event.setTargetKeyJson(targetKeys);
            event.setCostMs(Integer.valueOf((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start)));
            event.setRuleRevision(Long.valueOf(target.rule().getRevision()));
            event.setItemRevision(Long.valueOf(target.item().getRevision()));
            countTagged("audit.event.total",
                    "tenant", nonNull(event.getTenantId()),
                    "rule", nonNull(event.getRuleCode()),
                    "type", AuditEvent.TARGET_TYPE_METHOD);
            return event;
        } catch (RuntimeException e) {
            count("audit.render.error");
            log.warn("build audit event failed", e);
            return null;
        }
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
