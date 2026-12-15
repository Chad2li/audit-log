package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.config.CompiledCollectConfig;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.spi.AuditCollector;
import io.github.chad2li.audit.core.spel.SpelDynamicFunction;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * METHOD 规则业务字段采集。2.0 移除 dbLog/maskColumns，支持保留键
 * targetKeys（名称 -> SpEL），采集完成后求值，不进入 content_json。
 */
public class CollectEngine {
    private static final Logger log = LoggerFactory.getLogger(CollectEngine.class);
    private static final String COLLECTOR_NAMESPACE = "collector";

    private final SpelSandbox sandbox;
    private final CollectorNamespace collectorNamespace;

    public CollectEngine(SpelSandbox sandbox, java.util.List<AuditCollector> collectors) {
        this.sandbox = sandbox;
        this.collectorNamespace = new CollectorNamespace(collectors);
        sandbox.registerFunction(COLLECTOR_NAMESPACE, collectorNamespace);
    }

    /** 兼容入口：直接传入 collect_json 文本（无快照时使用）。 */
    public Map<String, Object> collect(String collectJson, CollectContext context) {
        return collect(CompiledCollectConfig.parseLenient(collectJson), context);
    }

    public Map<String, Object> collect(CompiledCollectConfig config, CollectContext context) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        if (config == null) {
            return result;
        }
        if (config.isInvalid()) {
            result.put("_meta", Collections.singletonMap("collectErrors",
                    Collections.singletonMap("collect_json", config.parseError())));
            return result;
        }
        if (config.values().isEmpty()) {
            return result;
        }
        Map<String, Object> variables = variables(context, result);
        Map<String, String> errors = new LinkedHashMap<String, String>();
        collectorNamespace.bind(context);
        try {
            for (Map.Entry<String, Object> entry : config.values().entrySet()) {
                String key = entry.getKey();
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
        } finally {
            collectorNamespace.clear();
        }
        if (!errors.isEmpty()) {
            Map<String, Object> meta = new LinkedHashMap<String, Object>();
            meta.put("truncated", false);
            meta.put("collectErrors", errors);
            result.put("_meta", meta);
        }
        return result;
    }

    /** 兼容入口：直接传入 collect_json 文本。 */
    public Map<String, Object> targetKeys(String collectJson, CollectContext context,
                                          Map<String, Object> collected) {
        return targetKeys(CompiledCollectConfig.parseLenient(collectJson), context, collected);
    }

    /**
     * 求值 targetKeys：名称 -> SpEL 对象，变量 #args/#result/#ctx/#collect。
     * 求值失败的键跳过，不影响其他键与事件构建。
     */
    public Map<String, Object> targetKeys(CompiledCollectConfig config, CollectContext context,
                                          Map<String, Object> collected) {
        Map<String, Object> keys = new LinkedHashMap<String, Object>();
        if (config == null || config.isInvalid() || config.targetKeys().isEmpty()) {
            return keys;
        }
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("args", context.getArgs());
        vars.put("result", context.getResult());
        vars.put("error", context.getError());
        vars.put("ctx", subjectMap(context.getSubject()));
        vars.put("method", context.getMethod());
        vars.put("collect", collected == null ? new LinkedHashMap<String, Object>() : collected);
        collectorNamespace.bind(context);
        try {
            for (Map.Entry<String, String> entry : config.targetKeys().entrySet()) {
                String expression = entry.getValue();
                try {
                    Object value = sandbox.evaluate(expression, vars);
                    if (value != null) {
                        keys.put(entry.getKey(), value);
                    }
                } catch (RuntimeException e) {
                    log.warn("evaluate targetKeys failed, key={}, expression={}", entry.getKey(), expression, e);
                }
            }
        } finally {
            collectorNamespace.clear();
        }
        return keys;
    }

    private Object evaluateValue(Object value, Map<String, Object> variables, CollectContext context) {
        if (!(value instanceof String)) {
            return value;
        }
        // collector 与普通函数共用统一 SpEL 解析/白名单调用路径（#collector.foo(...)）
        return sandbox.evaluate((String) value, variables);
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

    /** 以 SpEL 动态函数命名空间暴露所有 collector；当前 CollectContext 通过线程局部绑定。 */
    private static final class CollectorNamespace implements SpelDynamicFunction {
        private final Map<String, AuditCollector> collectors = new HashMap<String, AuditCollector>();
        private final ThreadLocal<CollectContext> context = new ThreadLocal<CollectContext>();

        private CollectorNamespace(java.util.List<AuditCollector> collectors) {
            if (collectors != null) {
                for (AuditCollector collector : collectors) {
                    if (collector != null && collector.key() != null) {
                        this.collectors.put(collector.key(), collector);
                    }
                }
            }
        }

        private void bind(CollectContext value) {
            context.set(value);
        }

        private void clear() {
            context.remove();
        }

        @Override
        public Object invoke(String method, Object[] arguments) {
            AuditCollector collector = collectors.get(method);
            if (collector == null) {
                throw new IllegalStateException("collector not found: " + method);
            }
            return collector.collect(context.get(), arguments == null ? new Object[0] : arguments);
        }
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
