package io.github.chad2li.audit.core.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.spi.AuditCollector;
import io.github.chad2li.audit.core.spi.DbChanges;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;
import io.github.chad2li.audit.core.spel.SpelSandbox;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class CollectEngine {
    private static final String COLLECTOR_PREFIX = "#collector.";

    private final SpelSandbox sandbox;
    private final Map<String, AuditCollector> collectors = new HashMap<String, AuditCollector>();
    private final ObjectMapper mapper = new ObjectMapper();

    public CollectEngine(SpelSandbox sandbox, List<AuditCollector> collectors) {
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
        Map<String, Object> variables = variables(context, result, config.get("dbLog"));
        Map<String, String> errors = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Object> entry : config.entrySet()) {
            String key = entry.getKey();
            if ("dbLog".equals(key)) {
                result.put("dbLog", dbLog(context.getDbChanges(), entry.getValue()));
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

    public List<String> dbLogTables(String collectJson) {
        return new ArrayList<String>(dbLogTableConfigs(collectJson).keySet());
    }

    /**
     * 从 collect_json 的 dbLog 配置解析每张表的采集参数。
     * 解析失败时返回空 Map，由 collect 阶段记录配置错误。
     */
    public Map<String, DbLogTableConfig> dbLogTableConfigs(String collectJson) {
        Map<String, DbLogTableConfig> configs = new LinkedHashMap<String, DbLogTableConfig>();
        if (collectJson == null || collectJson.trim().isEmpty()) {
            return configs;
        }
        try {
            Map<?, ?> config = mapper.readValue(collectJson, Map.class);
            Object dbLog = config.get("dbLog");
            if (dbLog instanceof Map) {
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) dbLog).entrySet()) {
                    Map<?, ?> tableConfig = entry.getValue() instanceof Map
                            ? (Map<?, ?>) entry.getValue() : Collections.emptyMap();
                    String primaryKey = stringValue(tableConfig.get("primaryKey"));
                    int maxRows = intValue(tableConfig.get("maxRows"), DbLogTableConfig.DEFAULT_MAX_ROWS);
                    configs.put(String.valueOf(entry.getKey()),
                            new DbLogTableConfig(primaryKey, maxRows));
                }
            }
        } catch (Exception ignored) {
            // invalid config is reported at collect time
        }
        return configs;
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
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
                String[] parts = argText.split(",");
                args = new Object[parts.length];
                for (int i = 0; i < parts.length; i++) {
                    args[i] = sandbox.evaluate(parts[i].trim(), variables);
                }
            }
            return collector.collect(context, args);
        }
        return sandbox.evaluate(expression, variables);
    }

    private Map<String, Object> variables(CollectContext context, Map<String, Object> result, Object dbLogConfig) {
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("args", context.getArgs());
        vars.put("result", context.getResult());
        vars.put("error", context.getError());
        vars.put("ctx", subjectMap(context.getSubject()));
        vars.put("method", context.getMethod());
        vars.put("dbLog", dbLog(context.getDbChanges(), dbLogConfig));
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

    private Map<String, Object> dbLog(DbChanges changes, Object config) {
        Map<String, Object> dbLog = new LinkedHashMap<String, Object>();
        if (changes == null) {
            return dbLog;
        }
        Map<?, ?> tablesConfig = config instanceof Map ? (Map<?, ?>) config : Collections.emptyMap();
        Set<String> tableNames = new LinkedHashSet<String>(changes.getTables().keySet());
        tableNames.addAll(changes.getTruncated().keySet());
        for (String tableName : tableNames) {
            List<DbChanges.RowDiff> tableRows = changes.getTables().get(tableName);
            if (tableRows == null) {
                tableRows = Collections.emptyList();
            }
            Map<?, ?> tableConfig = tablesConfig.get(tableName) instanceof Map
                    ? (Map<?, ?>) tablesConfig.get(tableName) : Collections.emptyMap();
            int maxRows = DbLogTableConfig.clampMaxRows(
                    intValue(tableConfig.get("maxRows"), DbLogTableConfig.DEFAULT_MAX_ROWS));
            List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
            Map<String, Object> table = new LinkedHashMap<String, Object>();
            Integer truncatedCount = changes.getTruncated().get(tableName);
            if (truncatedCount != null) {
                table.put("truncated", true);
                table.put("rowCount", truncatedCount);
            } else if (tableRows.size() > maxRows) {
                table.put("truncated", true);
                table.put("rowCount", tableRows.size());
            } else {
                for (DbChanges.RowDiff diff : tableRows) {
                    Map<String, Object> row = new LinkedHashMap<String, Object>();
                    row.put("original", filterColumns(diff.getOriginal(), tableConfig));
                    row.put("update", filterColumns(diff.getUpdate(), tableConfig));
                    rows.add(row);
                }
                table.put("rows", rows);
            }
            dbLog.put(tableName, table);
        }
        if (!changes.getSkipped().isEmpty()) {
            dbLog.put("_skipped", changes.getSkipped());
        }
        return dbLog;
    }

    private Map<String, Object> filterColumns(Map<String, Object> row, Map<?, ?> tableConfig) {
        Map<String, Object> filtered = new LinkedHashMap<String, Object>();
        if (row == null) {
            return filtered;
        }
        Object include = tableConfig.get("includeColumns");
        Object ignore = tableConfig.get("ignoreColumns");
        Object mask = tableConfig.get("maskColumns");
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            String column = entry.getKey();
            if (include instanceof List && !((List<?>) include).contains(column)) {
                continue;
            }
            if (ignore instanceof List && ((List<?>) ignore).contains(column)) {
                continue;
            }
            Object value = entry.getValue();
            if (mask instanceof Map && ((Map<?, ?>) mask).containsKey(column)) {
                value = maskValue(String.valueOf(((Map<?, ?>) mask).get(column)), value);
            }
            filtered.put(column, value);
        }
        return filtered;
    }

    /**
     * 仅 PHONE 做了保留前后段的特判；其余类型语义未定义，默认全掩码，
     * 避免把身份证、银行卡等未知格式的前几位写进审计记录。
     */
    private Object maskValue(String type, Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        if ("PHONE".equalsIgnoreCase(type) && text.length() >= 7) {
            return text.substring(0, 3) + "****" + text.substring(text.length() - 4);
        }
        return "****";
    }

    private int intValue(Object value, int defaultValue) {
        return value instanceof Number ? ((Number) value).intValue() : defaultValue;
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
