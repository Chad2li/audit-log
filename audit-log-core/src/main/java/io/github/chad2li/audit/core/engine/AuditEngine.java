package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.config.CompiledCollectConfig;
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

    private final RuleMatcher matcher;
    private final SpelSandbox sandbox;
    private final CollectEngine collectEngine;
    private final RenderEngine renderEngine;
    private final AuditEventPublisher publisher;
    private final EngineSupport support;

    public AuditEngine(SnapshotManager snapshots, RuleMatcher matcher, SpelSandbox sandbox,
                       CollectEngine collectEngine, RenderEngine renderEngine,
                       AuditContextProvider contextProvider, AuditEventPublisher publisher,
                       AuditMetrics metrics) {
        this.matcher = matcher;
        this.sandbox = sandbox;
        this.collectEngine = collectEngine;
        this.renderEngine = renderEngine;
        this.publisher = publisher;
        this.support = new EngineSupport(snapshots, sandbox, contextProvider, metrics, log);
    }

    @Override
    public Object intercept(AuditInvocation invocation) throws Throwable {
        long start = System.currentTimeMillis();
        MethodInfo method = invocation.method();
        AuditSubject subject = support.subject();
        CompiledSnapshot snapshot = support.snapshot();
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
            support.count("audit.condition.filtered");
        }
        if (target == null) {
            support.count("audit.match.none");
        } else {
            AuditEvent event = build(snapshot, target, invocation, subject, result, error, start);
            if (event != null) {
                try {
                    if (publisher != null) {
                        publisher.publish(event);
                    }
                } catch (RuntimeException e) {
                    support.count("audit.deliver.error");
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

    private CompiledCollectConfig collectConfig(CompiledSnapshot snapshot, AuditRule rule) {
        if (snapshot != null) {
            CompiledCollectConfig config = snapshot.methodCollect(rule);
            if (config != null) {
                return config;
            }
        }
        return CompiledCollectConfig.parseLenient(rule.getCollectJson());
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
        vars.put("ctx", support.subjectMap(subject));
        vars.put("method", invocation.method());
        try {
            return Boolean.TRUE.equals(sandbox.evaluate(expression, vars, Boolean.class));
        } catch (AuditSpelException e) {
            support.count("audit.spel.error");
            return false;
        } catch (RuntimeException e) {
            support.count("audit.spel.error");
            return false;
        }
    }

    private AuditEvent build(CompiledSnapshot snapshot, SelectedRule target, AuditInvocation invocation,
                             AuditSubject subject, Object result, Throwable error, long start) {
        try {
            CollectContext collectContext = new CollectContext();
            collectContext.setArgs(invocation.args());
            collectContext.setResult(result);
            collectContext.setError(error);
            collectContext.setSubject(subject);
            collectContext.setMethod(invocation.method());
            CompiledCollectConfig collectConfig = collectConfig(snapshot, target.rule());
            Map<String, Object> content = collectEngine.collect(collectConfig, collectContext);
            Map<String, Object> targetKeys = collectEngine.targetKeys(collectConfig, collectContext, content);

            RenderContext renderContext = new RenderContext();
            renderContext.setCollect(content);
            renderContext.setSubject(subject);
            renderContext.setArgs(invocation.args());
            renderContext.setResult(result);
            renderContext.setMethod(invocation.method());

            AuditEvent event = new AuditEvent();
            event.setTenantId(support.nonNull(support.trim(subject.getTenantId(), TENANT_ID_MAX)));
            event.setItemId(target.item().getId());
            event.setRuleId(target.rule().getId());
            event.setItemCode(support.nonNull(support.trim(target.item().getItemCode(), CODE_MAX)));
            event.setRuleCode(support.nonNull(support.trim(target.rule().getRuleCode(), RULE_CODE_MAX)));
            event.setModule(support.nonNull(support.trim(target.item().getModule(), MODULE_MAX)));
            event.setTargetType(AuditEvent.TARGET_TYPE_METHOD);
            event.setTitle(support.trim(renderEngine.render(target.item().getTitleSpel(), renderContext), TITLE_MAX));
            event.setContent(support.trim(renderEngine.render(target.item().getContentSpel(), renderContext), CONTENT_MAX));
            event.setContentJson(content);
            event.setContentSchemaVersion(1);
            event.setStatus(error == null ? AuditEvent.Status.SUCCESS : AuditEvent.Status.FAILED);
            if (error != null) {
                event.setErrorType(support.trim(error.getClass().getName(), ERROR_TYPE_MAX));
                event.setErrorMsg(support.trim(error.getMessage(), ERROR_MSG_MAX));
            }
            event.setOperatorId(support.trim(subject.getOperatorId(), OPERATOR_ID_MAX));
            event.setOperatorName(support.trim(subject.getOperatorName(), OPERATOR_NAME_MAX));
            event.setTraceId(support.trim(subject.getTraceId(), TRACE_ID_MAX));
            event.setRequestId(support.trim(subject.getRequestId(), REQUEST_ID_MAX));
            event.setIp(support.trim(subject.getIp(), IP_MAX));
            event.setTargetKeyJson(targetKeys);
            event.setCostMs(Integer.valueOf((int) Math.min(Integer.MAX_VALUE, System.currentTimeMillis() - start)));
            event.setRuleRevision(Long.valueOf(target.rule().getRevision()));
            event.setItemRevision(Long.valueOf(target.item().getRevision()));
            support.countTagged("audit.event.total",
                    "tenant", support.nonNull(event.getTenantId()),
                    "rule", support.nonNull(event.getRuleCode()),
                    "type", AuditEvent.TARGET_TYPE_METHOD);
            return event;
        } catch (RuntimeException e) {
            support.count("audit.render.error");
            log.warn("build audit event failed", e);
            return null;
        }
    }
}
