package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditMetrics;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class RenderEngine {
    private final SpelSandbox sandbox;
    private final AuditMetrics metrics;

    public RenderEngine(SpelSandbox sandbox) {
        this(sandbox, null);
    }

    public RenderEngine(SpelSandbox sandbox, AuditMetrics metrics) {
        this.sandbox = sandbox;
        this.metrics = metrics;
    }

    public String render(String template, RenderContext context) {
        if (template == null || template.trim().isEmpty()) {
            return null;
        }
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("collect", context.getCollect());
        vars.put("ctx", subjectMap(context.getSubject()));
        vars.put("args", context.getArgs());
        vars.put("result", context.getResult());
        vars.put("method", context.getMethod());
        return evaluate(template, vars);
    }

    /** DB 事件渲染：变量只有 #collect 与 #ctx；#args/#result/#method 为 null。 */
    public String renderForDb(String template, Map<String, Object> collect, AuditSubject subject) {
        if (template == null || template.trim().isEmpty()) {
            return null;
        }
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("collect", collect);
        vars.put("ctx", subjectMap(subject));
        vars.put("args", null);
        vars.put("result", null);
        vars.put("method", null);
        return evaluate(template, vars);
    }

    private String evaluate(String template, Map<String, Object> vars) {
        try {
            Object value = sandbox.evaluate(template, vars);
            return value == null ? null : String.valueOf(value);
        } catch (RuntimeException e) {
            if (metrics != null) {
                try {
                    metrics.increment("audit.spel.error");
                } catch (RuntimeException ignored) {
                    // metrics must not break rendering
                }
            }
            return null;
        }
    }

    private Map<String, Object> subjectMap(AuditSubject subject) {
        Map<String, Object> map = new LinkedHashMap<String, Object>();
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
}
