package io.github.chad2li.audit.core.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import io.github.chad2li.audit.core.spi.AuditConfigException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 将强类型规则配置序列化为 condition_json / collect_json。
 * 与 {@link RuleConfigParser} 成对使用，保证配置构造与解析校验只有一份语义。
 */
public final class RuleConfigWriter {
    private static final ObjectMapper JSON = new ObjectMapper();

    private RuleConfigWriter() {
    }

    public static String writeDbCondition(DbRuleConfig config) {
        Map<String, Object> json = new LinkedHashMap<String, Object>();
        json.put("table", config.getTable());
        if (config.getOperations() != null) {
            json.put("operations", config.getOperations());
        }
        if (config.getCondition() != null && !config.getCondition().trim().isEmpty()) {
            json.put("condition", config.getCondition());
        }
        return write(json);
    }

    public static String writeDbCollect(DbCollectConfig config) {
        Map<String, Object> json = new LinkedHashMap<String, Object>();
        if (config.getIncludeColumns() != null) {
            json.put("includeColumns", config.getIncludeColumns());
        }
        if (config.getIgnoreColumns() != null) {
            json.put("ignoreColumns", config.getIgnoreColumns());
        }
        if (config.getPrimaryKey() != null) {
            json.put("primaryKey", config.getPrimaryKey());
        }
        if (config.getMaxRows() != null) {
            json.put("maxRows", config.getMaxRows());
        }
        if (config.getTargetKeys() != null) {
            json.put("targetKeys", config.getTargetKeys());
        }
        return write(json);
    }

    private static String write(Map<String, Object> json) {
        try {
            return JSON.writeValueAsString(json);
        } catch (Exception e) {
            throw new AuditConfigException("serialize rule config failed: " + e.getMessage(), e);
        }
    }
}
