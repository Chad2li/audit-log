package io.github.chad2li.audit.core.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.spi.AuditCollector;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * METHOD 规则业务字段采集。2.0 移除 dbLog/maskColumns，支持保留键
 * targetKeys（名称 -> SpEL），采集完成后求值，不进入 content_json。
 */
public class CollectEngine {
    private static final Logger log = LoggerFactory.getLogger(CollectEngine.class);
    private static final String COLLECTOR_PREFIX = "#collector.";
    private static final String TARGET_KEYS = "targetKeys";

    private final SpelSandbox sandbox;
    private final Map<String, AuditCollector> collectors = new HashMap<String, AuditCollector>();
    private final ObjectMapper mapper = new ObjectMapper();

    public CollectEngine(SpelSandbox sandbox, java.util.List<AuditCollector> collectors) {
        this.sandbox = sandbox;
        if (collectors != null) {
            for (AuditCollector collector : collectors) {
                this.collectors.put(collector.key(), collector);
            }
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> collect(String collectJson, CollectContext context) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        if (collectJson == null || collectJson.trim().isEmpty()) {
            return result;
        }
        Map<String, Object> config;
        try {
            config = mapper.readValue(collectJson, Map.class);
        } catch (Exception e) {
            result.put("_meta", Collections.singletonMap("collectErrors",
                    Collections.singletonMap("collect_json", e.getMessage())));
            return result;
        }
        Map<String, Object> variables = variables(context, result);
        Map<String, String> errors = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Object> entry : config.entrySet()) {
            String key = entry.getKey();
            if (TARGET_KEYS.equals(key)) {
                continue;
            }
            if ("http".equals(key)) {
                result.put("http", http(context.getSubject()));
                continue;
            }
            Object value = entry.getValue();
            try {
                Object evaluated = evaluateValue(value, variables, context);
                expand(result, key, evaluated);
            } catch (RuntimeException e) {
                expand(result, key, null);
                errors.put(key, e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            Map<String, Object> meta = new LinkedHashMap<String, Object>();
            meta.put("truncated", false);
            meta.put("collectErrors", errors);
            result.put("_meta", meta);
        }
        return result;
    }

    /**
     * 求值 targetKeys：名称 -> SpEL 对象，变量 #args/#result/#ctx/#collect。
     * 求值失败的键跳过，不影响其他键与事件构建。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> targetKeys(String collectJson, CollectContext context,
                                          Map<String, Object> collected) {
        Map<String, Object> keys = new LinkedHashMap<String, Object>();
        if (collectJson == null || collectJson.trim().isEmpty()) {
            return keys;
        }
        Map<String, Object> config;
        try {
            config = mapper.readValue(collectJson, Map.class);
        } catch (Exception e) {
            return keys;
        }
        Object targetKeys = config.get(TARGET_KEYS);
        if (!(targetKeys instanceof Map)) {
            return keys;
        }
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("args", context.getArgs());
        vars.put("result", context.getResult());
        vars.put("error", context.getError());
        vars.put("ctx", subjectMap(context.getSubject()));
        vars.put("method", context.getMethod());
        vars.put("collect", collected == null ? new LinkedHashMap<String, Object>() : collected);
        for (Map.Entry<String, Object> entry : ((Map<String, Object>) targetKeys).entrySet()) {
            Object expression = entry.getValue();
            if (!(expression instanceof String)) {
                continue;
            }
            try {
                Object value = sandbox.evaluate((String) expression, vars);
                if (value != null) {
                    keys.put(entry.getKey(), value);
                }
            } catch (RuntimeException e) {
                log.warn("evaluate targetKeys failed, key={}, expression={}", entry.getKey(), expression, e);
            }
        }
        return keys;
    }

    private Object evaluateValue(Object value, Map<String, Object> variables, CollectContext context) {
        if (!(value instanceof String)) {
            return value;
        }
        String expression = (String) value;
        if (expression.startsWith(COLLECTOR_PREFIX) && expression.endsWith(")")) {
            int open = expression.indexOf('(');
            String key = expression.substring(COLLECTOR_PREFIX.length(), open);
            AuditCollector collector = collectors.get(key);
            if (collector == null) {
                throw new IllegalStateException("collector not found: " + key);
            }
            String argText = expression.substring(open + 1, expression.length() - 1).trim();
            Object[] args = new Object[0];
            if (!argText.isEmpty()) {
                List<String> parts = splitArguments(argText);
                args = new Object[parts.size()];
                for (int i = 0; i < parts.size(); i++) {
                    args[i] = sandbox.evaluate(parts.get(i), variables);
                }
            }
            return collector.collect(context, args);
        }
        return sandbox.evaluate(expression, variables);
    }

    /** 按顶层逗号切分 collector 参数，忽略括号/方括号/花括号嵌套与字符串字面量中的逗号。 */
    private List<String> splitArguments(String text) {
        List<String> parts = new ArrayList<String>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                current.append(c);
                if (c == quote) {
                    if (i + 1 < text.length() && text.charAt(i + 1) == quote) {
                        current.append(text.charAt(++i));
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
                current.append(c);
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
                current.append(c);
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
                current.append(c);
            } else if (c == ',' && depth == 0) {
                parts.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString().trim());
        return parts;
    }

    private Map<String, Object> variables(CollectContext context, Map<String, Object> result) {
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("args", context.getArgs());
        vars.put("result", context.getResult());
        vars.put("error", context.getError());
        vars.put("ctx", subjectMap(context.getSubject()));
        vars.put("method", context.getMethod());
        vars.put("collect", result);
        return vars;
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

    private Map<String, Object> http(AuditSubject subject) {
        Map<String, Object> http = new LinkedHashMap<String, Object>();
        if (subject != null) {
            http.put("ip", subject.getIp());
            http.put("requestId", subject.getRequestId());
            http.put("userAgent", subject.getUserAgent());
        }
        return http;
    }

    @SuppressWarnings("unchecked")
    private void expand(Map<String, Object> target, String path, Object value) {
        String[] parts = path.split("\\.");
        Map<String, Object> cursor = target;
        for (int i = 0; i < parts.length - 1; i++) {
            Object next = cursor.get(parts[i]);
            if (!(next instanceof Map)) {
                next = new LinkedHashMap<String, Object>();
                cursor.put(parts[i], next);
            }
            cursor = (Map<String, Object>) next;
        }
        cursor.put(parts[parts.length - 1], value);
    }
}
