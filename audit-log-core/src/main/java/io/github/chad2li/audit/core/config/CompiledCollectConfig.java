package io.github.chad2li.audit.core.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditConfigException;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 构建期解析后的 METHOD collect_json：每条规则只解析一次 Jackson，
 * 求值时直接复用解析结果，避免 collect 与 targetKeys 各自解析。
 */
public final class CompiledCollectConfig {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String TARGET_KEYS = "targetKeys";

    private final Map<String, Object> values;
    private final Map<String, String> targetKeys;
    private final String parseError;

    private CompiledCollectConfig(Map<String, Object> values, Map<String, String> targetKeys,
                                   String parseError) {
        this.values = values;
        this.targetKeys = targetKeys;
        this.parseError = parseError;
    }

    /** 供构建期解析合法配置；JSON 非法时抛出 {@link AuditConfigException}。 */
    @SuppressWarnings("unchecked")
    public static CompiledCollectConfig parse(String json, AuditRule rule) {
        if (json == null || json.trim().isEmpty()) {
            return new CompiledCollectConfig(Collections.<String, Object>emptyMap(),
                    Collections.<String, String>emptyMap(), null);
        }
        Map<String, Object> config;
        try {
            config = JSON.readValue(json, Map.class);
        } catch (Exception e) {
            throw new AuditConfigException("rule " + (rule == null ? "null" : rule.getRuleCode())
                    + ": invalid collect_json JSON: " + e.getMessage(), e);
        }
        if (config == null) {
            return new CompiledCollectConfig(Collections.<String, Object>emptyMap(),
                    Collections.<String, String>emptyMap(), null);
        }
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        Map<String, String> targetKeys = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Object> entry : config.entrySet()) {
            if (TARGET_KEYS.equals(entry.getKey())) {
                Object raw = entry.getValue();
                if (raw instanceof Map) {
                    for (Map.Entry<?, ?> keyEntry : ((Map<?, ?>) raw).entrySet()) {
                        if (keyEntry.getKey() != null && keyEntry.getValue() instanceof String) {
                            targetKeys.put(String.valueOf(keyEntry.getKey()), (String) keyEntry.getValue());
                        }
                    }
                }
                continue;
            }
            values.put(entry.getKey(), entry.getValue());
        }
        return new CompiledCollectConfig(Collections.unmodifiableMap(values),
                Collections.unmodifiableMap(targetKeys), null);
    }

    /** 供无快照回退路径使用：记录解析错误而抛出，保持旧行为。 */
    @SuppressWarnings("unchecked")
    public static CompiledCollectConfig parseLenient(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new CompiledCollectConfig(Collections.<String, Object>emptyMap(),
                    Collections.<String, String>emptyMap(), null);
        }
        try {
            Map<String, Object> config = JSON.readValue(json, Map.class);
            if (config == null) {
                return new CompiledCollectConfig(Collections.<String, Object>emptyMap(),
                        Collections.<String, String>emptyMap(), null);
            }
            Map<String, Object> values = new LinkedHashMap<String, Object>();
            Map<String, String> targetKeys = new LinkedHashMap<String, String>();
            for (Map.Entry<String, Object> entry : config.entrySet()) {
                if (TARGET_KEYS.equals(entry.getKey())) {
                    Object raw = entry.getValue();
                    if (raw instanceof Map) {
                        for (Map.Entry<?, ?> keyEntry : ((Map<?, ?>) raw).entrySet()) {
                            if (keyEntry.getKey() != null && keyEntry.getValue() instanceof String) {
                                targetKeys.put(String.valueOf(keyEntry.getKey()), (String) keyEntry.getValue());
                            }
                        }
                    }
                } else {
                    values.put(entry.getKey(), entry.getValue());
                }
            }
            return new CompiledCollectConfig(Collections.unmodifiableMap(values),
                    Collections.unmodifiableMap(targetKeys), null);
        } catch (Exception e) {
            return new CompiledCollectConfig(Collections.<String, Object>emptyMap(),
                    Collections.<String, String>emptyMap(), e.getMessage());
        }
    }

    public Map<String, Object> values() { return values; }
    public Map<String, String> targetKeys() { return targetKeys; }
    public String parseError() { return parseError; }
    public boolean isInvalid() { return parseError != null; }
}
