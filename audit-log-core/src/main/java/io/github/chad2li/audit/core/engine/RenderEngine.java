package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.spel.SpelSandbox;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public class RenderEngine {
    private final SpelSandbox sandbox;

    public RenderEngine(SpelSandbox sandbox) {
        this.sandbox = sandbox;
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
        try {
            Object value = sandbox.evaluate(template, vars);
            return value == null ? null : String.valueOf(value);
        } catch (RuntimeException e) {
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
