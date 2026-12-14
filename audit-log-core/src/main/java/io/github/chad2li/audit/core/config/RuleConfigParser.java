package io.github.chad2li.audit.core.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import io.github.chad2li.audit.core.model.MethodRuleConfig;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 解析并校验 condition_json / collect_json。所有不合法配置抛出
 * {@link AuditConfigException}，消息带 rule_code，便于快照加载期 fail-fast 定位。
 */
public final class RuleConfigParser {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final SpelExpressionParser SPEL_PARSER = new SpelExpressionParser();

    private static final Set<String> METHOD_CONDITION_KEYS = new HashSet<String>(Arrays.asList(
            "classPattern", "methodPattern", "annotationPattern", "argsTypePatterns",
            "returnTypePattern", "excludePattern", "condition"));
    private static final Set<String> DB_CONDITION_KEYS = new HashSet<String>(Arrays.asList(
            "table", "operations", "condition"));
    private static final Set<String> DB_COLLECT_KEYS = new HashSet<String>(Arrays.asList(
            "includeColumns", "ignoreColumns", "primaryKey", "maxRows", "targetKeys"));
    private static final Set<String> OPERATIONS = new HashSet<String>(Arrays.asList(
            DbRuleConfig.INSERT, DbRuleConfig.UPDATE, DbRuleConfig.DELETE));

    private RuleConfigParser() {
    }

    public static MethodRuleConfig parseMethod(AuditRule rule) {
        JsonNode root = readObject(rule.getConditionJson(), "condition_json", rule);
        rejectUnknownKeys(root, METHOD_CONDITION_KEYS, "condition_json", rule);
        MethodRuleConfig config = new MethodRuleConfig();
        config.setClassPattern(text(root, "classPattern", rule));
        config.setMethodPattern(text(root, "methodPattern", rule));
        config.setAnnotationPattern(text(root, "annotationPattern", rule));
        config.setArgsTypePatterns(stringList(root, "argsTypePatterns", false, rule));
        config.setReturnTypePattern(text(root, "returnTypePattern", rule));
        config.setExcludePattern(text(root, "excludePattern", rule));
        config.setCondition(text(root, "condition", rule));
        if (isBlank(config.getClassPattern()) && isBlank(config.getMethodPattern())
                && isBlank(config.getAnnotationPattern())) {
            throw new AuditConfigException("rule " + code(rule)
                    + ": METHOD rule requires at least one of classPattern/methodPattern/annotationPattern");
        }
        validateSpel(config.getCondition(), "condition", rule);
        return config;
    }

    public static void validateMethodCollect(AuditRule rule) {
        JsonNode root = readObject(rule.getCollectJson(), "collect_json", rule);
        if (root.has("dbLog")) {
            throw new AuditConfigException("rule " + code(rule)
                    + ": METHOD collect_json must not contain dbLog");
        }
        if (root.has("targetKeys") && !root.get("targetKeys").isNull()) {
            JsonNode targetKeys = root.get("targetKeys");
            if (!targetKeys.isObject()) {
                throw new AuditConfigException("rule " + code(rule)
                        + ": METHOD collect_json.targetKeys must be an object of name -> SpEL");
            }
            Iterator<String> names = targetKeys.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (isBlank(name)) {
                    throw new AuditConfigException("rule " + code(rule)
                            + ": METHOD collect_json.targetKeys contains blank name");
                }
                JsonNode value = targetKeys.get(name);
                if (value == null || !value.isTextual()) {
                    throw new AuditConfigException("rule " + code(rule)
                            + ": METHOD collect_json.targetKeys." + name + " must be a SpEL string");
                }
                validateSpel(value.asText(), "collect_json.targetKeys." + name, rule);
            }
        }
    }

    public static DbRuleConfig parseDb(AuditRule rule) {
        JsonNode root = readObject(rule.getConditionJson(), "condition_json", rule);
        rejectUnknownKeys(root, DB_CONDITION_KEYS, "condition_json", rule);
        DbRuleConfig config = new DbRuleConfig();
        String table = text(root, "table", rule);
        if (isBlank(table)) {
            throw new AuditConfigException("rule " + code(rule) + ": DB rule requires non-empty table");
        }
        config.setTable(table.trim());
        JsonNode operations = root.get("operations");
        if (operations == null || operations.isNull()) {
            config.setOperations(new ArrayList<String>(DbRuleConfig.ALL_OPERATIONS));
        } else {
            if (!operations.isArray()) {
                throw new AuditConfigException("rule " + code(rule)
                        + ": operations must be an array of INSERT/UPDATE/DELETE");
            }
            if (operations.size() == 0) {
                throw new AuditConfigException("rule " + code(rule)
                        + ": operations must not be empty");
            }
            Set<String> parsed = new LinkedHashSet<String>();
            for (JsonNode node : operations) {
                if (node == null || !node.isTextual()) {
                    throw new AuditConfigException("rule " + code(rule)
                            + ": operations must contain strings only");
                }
                String operation = node.asText();
                if (!OPERATIONS.contains(operation)) {
                    throw new AuditConfigException("rule " + code(rule)
                            + ": unknown operation: " + operation);
                }
                parsed.add(operation);
            }
            config.setOperations(new ArrayList<String>(parsed));
        }
        config.setCondition(text(root, "condition", rule));
        validateSpel(config.getCondition(), "condition", rule);
        return config;
    }

    public static DbCollectConfig parseDbCollect(AuditRule rule) {
        JsonNode root = readObject(rule.getCollectJson(), "collect_json", rule);
        rejectUnknownKeys(root, DB_COLLECT_KEYS, "collect_json", rule);
        DbCollectConfig config = new DbCollectConfig();
        List<String> include = stringList(root, "includeColumns", false, rule);
        config.setIncludeColumns(include);
        config.setIgnoreColumns(stringList(root, "ignoreColumns", false, rule));
        String primaryKey = text(root, "primaryKey", rule);
        if (primaryKey != null) {
            if (isBlank(primaryKey)) {
                throw new AuditConfigException("rule " + code(rule) + ": primaryKey must not be blank");
            }
            config.setPrimaryKey(primaryKey.trim());
        } else {
            config.setPrimaryKey(DbCollectConfig.DEFAULT_PRIMARY_KEY);
        }
        JsonNode maxRows = root.get("maxRows");
        if (maxRows != null && !maxRows.isNull()) {
            if (!maxRows.isIntegralNumber()) {
                throw new AuditConfigException("rule " + code(rule)
                        + ": maxRows must be a positive integer");
            }
            int value = maxRows.asInt();
            if (value <= 0) {
                throw new AuditConfigException("rule " + code(rule)
                        + ": maxRows must be a positive integer");
            }
            config.setMaxRows(Integer.valueOf(Math.min(value, 10000)));
        }
        JsonNode targetKeys = root.get("targetKeys");
        if (targetKeys != null && !targetKeys.isNull()) {
            List<String> keys = stringList(root, "targetKeys", true, rule);
            if (keys == null || keys.isEmpty()) {
                throw new AuditConfigException("rule " + code(rule)
                        + ": targetKeys must be a non-empty array of column names");
            }
            for (String key : keys) {
                if (isBlank(key)) {
                    throw new AuditConfigException("rule " + code(rule)
                            + ": targetKeys contains blank column name");
                }
            }
            config.setTargetKeys(keys);
        }
        return config;
    }

    private static JsonNode readObject(String json, String fieldName, AuditRule rule) {
        if (json == null || json.trim().isEmpty()) {
            throw new AuditConfigException("rule " + code(rule) + ": " + fieldName + " is empty");
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            if (node == null || !node.isObject()) {
                throw new AuditConfigException("rule " + code(rule) + ": " + fieldName + " must be a JSON object");
            }
            return node;
        } catch (AuditConfigException e) {
            throw e;
        } catch (Exception e) {
            throw new AuditConfigException("rule " + code(rule) + ": invalid " + fieldName
                    + " JSON: " + e.getMessage(), e);
        }
    }

    private static void rejectUnknownKeys(JsonNode root, Set<String> allowed, String fieldName, AuditRule rule) {
        Iterator<String> names = root.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (!allowed.contains(name)) {
                throw new AuditConfigException("rule " + code(rule) + ": unknown key '" + name
                        + "' in " + fieldName);
            }
        }
    }

    private static String text(JsonNode root, String field, AuditRule rule) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            throw new AuditConfigException("rule " + code(rule) + ": " + field + " must be a string");
        }
        String value = node.asText();
        return isBlank(value) ? null : value;
    }

    private static List<String> stringList(JsonNode root, String field, boolean requiredNonEmpty, AuditRule rule) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isArray()) {
            throw new AuditConfigException("rule " + code(rule) + ": " + field + " must be an array of strings");
        }
        List<String> values = new ArrayList<String>();
        for (JsonNode item : node) {
            if (item == null || !item.isTextual()) {
                throw new AuditConfigException("rule " + code(rule) + ": " + field + " must contain strings only");
            }
            values.add(item.asText());
        }
        if (requiredNonEmpty && values.isEmpty()) {
            return Collections.emptyList();
        }
        return values;
    }

    private static void validateSpel(String expression, String field, AuditRule rule) {
        if (isBlank(expression)) {
            return;
        }
        try {
            SPEL_PARSER.parseExpression(expression.trim());
        } catch (Exception e) {
            throw new AuditConfigException("rule " + code(rule) + ": invalid SpEL in " + field
                    + ": " + e.getMessage(), e);
        }
    }

    private static String code(AuditRule rule) {
        return rule == null ? "null" : String.valueOf(rule.getRuleCode());
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
