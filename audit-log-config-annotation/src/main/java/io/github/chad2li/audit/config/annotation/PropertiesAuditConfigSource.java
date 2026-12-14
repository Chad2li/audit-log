package io.github.chad2li.audit.config.annotation;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.config.RuleConfigParser;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import io.github.chad2li.audit.core.snapshot.ContentHash;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * properties/yml 声明的 DB 表规则配置源。只支持默认租户，生成 DB 规则与合成 item。
 */
public class PropertiesAuditConfigSource implements AuditConfigSource {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final List<TableRule> tableRules;

    public PropertiesAuditConfigSource() {
        this.tableRules = new ArrayList<TableRule>();
    }

    public PropertiesAuditConfigSource(Collection<TableRule> tableRules) {
        this.tableRules = new ArrayList<TableRule>();
        if (tableRules != null) {
            for (TableRule rule : tableRules) {
                if (rule != null) {
                    this.tableRules.add(rule);
                }
            }
        }
    }

    public PropertiesAuditConfigSource(TableRule... tableRules) {
        this.tableRules = new ArrayList<TableRule>();
        if (tableRules != null) {
            for (TableRule rule : tableRules) {
                if (rule != null) {
                    this.tableRules.add(rule);
                }
            }
        }
    }

    @Override public String name() { return "table-rules"; }
    @Override public int order() { return 50; }
    @Override public boolean refreshable() { return false; }

    @Override
    public void refresh() { }

    @Override
    public AuditSnapshot load() {
        Map<String, AuditItem> itemsByCode = new LinkedHashMap<String, AuditItem>();
        List<AuditRule> rules = new ArrayList<AuditRule>();
        for (TableRule tableRule : tableRules) {
            if (tableRule == null) {
                continue;
            }
            String table = trimToNull(tableRule.getTable());
            String itemCode = trimToNull(tableRule.getItemCode());
            if (table == null) {
                throw new AuditConfigException("table-rules: table is required");
            }
            if (itemCode == null) {
                throw new AuditConfigException("table-rules: item-code is required, table=" + table);
            }
            AuditItem item = itemsByCode.get(itemCode);
            if (item == null) {
                item = new AuditItem();
                item.setId(stableId("item:" + itemCode));
                item.setItemCode(itemCode);
                item.setModule(emptyToNull(tableRule.getModule()));
                item.setTitleSpel(emptyToNull(tableRule.getTitle()));
                item.setContentSpel(emptyToNull(tableRule.getContent()));
                item.setPriority(tableRule.getItemPriority() == null ? 100 : tableRule.getItemPriority());
                item.setEnabled(tableRule.getEnabled() == null || tableRule.getEnabled());
                itemsByCode.put(itemCode, item);
            }
            String ruleCode = trimToNull(tableRule.getRuleCode());
            if (ruleCode == null) {
                ruleCode = itemCode + "_" + table.toUpperCase(Locale.ROOT);
            }
            AuditRule rule = new AuditRule();
            rule.setId(stableId("rule:" + ruleCode));
            rule.setTenantId("");
            rule.setRuleCode(ruleCode);
            rule.setItemId(item.getId());
            rule.setPriority(tableRule.getPriority() == null ? 100 : tableRule.getPriority());
            rule.setTargetType(AuditRule.TargetType.DB);
            rule.setConditionJson(conditionJson(tableRule, table));
            rule.setCollectJson(collectJson(tableRule));
            rule.setEnabled(tableRule.getEnabled() == null || tableRule.getEnabled());
            // 加载时即校验，保证错误配置 fail-fast
            RuleConfigParser.parseDb(rule);
            RuleConfigParser.parseDbCollect(rule);
            rules.add(rule);
        }
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        for (AuditItem item : itemsByCode.values()) {
            item.setRevision(ContentHash.revision(canonical(item)));
            items.put(item.getId(), item);
        }
        for (AuditRule rule : rules) {
            rule.setRevision(ContentHash.revision(canonical(rule)));
        }
        long revision = ContentHash.revision(canonicalSnapshot(items, rules));
        return new DefaultAuditSnapshot(revision, rules,
                Collections.<String, List<AuditRule>>emptyMap(), items);
    }

    private String conditionJson(TableRule tableRule, String table) {
        Map<String, Object> json = new LinkedHashMap<String, Object>();
        json.put("table", table);
        if (tableRule.getOperations() != null) {
            json.put("operations", tableRule.getOperations());
        }
        if (!isBlank(tableRule.getCondition())) {
            json.put("condition", tableRule.getCondition());
        }
        return writeJson(json);
    }

    private String collectJson(TableRule tableRule) {
        Map<String, Object> json = new LinkedHashMap<String, Object>();
        if (tableRule.getIncludeColumns() != null) {
            json.put("includeColumns", tableRule.getIncludeColumns());
        }
        if (tableRule.getIgnoreColumns() != null) {
            json.put("ignoreColumns", tableRule.getIgnoreColumns());
        }
        if (!isBlank(tableRule.getPrimaryKey())) {
            json.put("primaryKey", tableRule.getPrimaryKey().trim());
        }
        if (tableRule.getMaxRows() != null) {
            json.put("maxRows", tableRule.getMaxRows());
        }
        if (tableRule.getTargetKeys() != null) {
            json.put("targetKeys", tableRule.getTargetKeys());
        }
        return writeJson(json);
    }

    private String writeJson(Map<String, Object> json) {
        try {
            return JSON.writeValueAsString(json);
        } catch (Exception e) {
            throw new AuditConfigException("serialize table-rule failed: " + e.getMessage(), e);
        }
    }

    private String canonical(AuditItem item) {
        StringBuilder sb = new StringBuilder();
        append(sb, item.getId());
        append(sb, item.getItemCode());
        append(sb, item.getModule());
        append(sb, item.getTitleSpel());
        append(sb, item.getContentSpel());
        append(sb, item.getPriority());
        append(sb, item.isEnabled());
        return sb.toString();
    }

    private String canonical(AuditRule rule) {
        StringBuilder sb = new StringBuilder();
        append(sb, rule.getId());
        append(sb, rule.getRuleCode());
        append(sb, rule.getItemId());
        append(sb, rule.getPriority());
        append(sb, rule.getTargetType());
        append(sb, rule.getConditionJson());
        append(sb, rule.getCollectJson());
        append(sb, rule.isEnabled());
        return sb.toString();
    }

    private String canonicalSnapshot(Map<Long, AuditItem> items, List<AuditRule> rules) {
        List<String> parts = new ArrayList<String>();
        for (AuditItem item : items.values()) {
            parts.add("item\u0002" + canonical(item));
        }
        for (AuditRule rule : rules) {
            parts.add("rule\u0002" + canonical(rule));
        }
        Collections.sort(parts);
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            append(sb, part);
        }
        return sb.toString();
    }

    private void append(StringBuilder sb, Object value) {
        sb.append('\u0001');
        if (value != null) {
            sb.append(value);
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private String trimToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private String emptyToNull(String value) {
        return isBlank(value) ? null : value;
    }

    private long stableId(String text) {
        long hash = 1125899906842597L;
        for (int i = 0; i < text.length(); i++) {
            hash = 31 * hash + text.charAt(i);
        }
        return hash & Long.MAX_VALUE;
    }

    public List<TableRule> getTableRules() {
        return Collections.unmodifiableList(tableRules);
    }

    public static class TableRule {
        private String table;
        private String itemCode;
        private String ruleCode;
        private String module;
        private String title;
        private String content;
        private List<String> operations;
        private String condition;
        private List<String> includeColumns;
        private List<String> ignoreColumns;
        private String primaryKey;
        private Integer maxRows;
        private List<String> targetKeys;
        private Integer priority;
        private Integer itemPriority;
        private Boolean enabled;

        public String getTable() { return table; }
        public void setTable(String table) { this.table = table; }
        public String getItemCode() { return itemCode; }
        public void setItemCode(String itemCode) { this.itemCode = itemCode; }
        public String getRuleCode() { return ruleCode; }
        public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
        public String getModule() { return module; }
        public void setModule(String module) { this.module = module; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public List<String> getOperations() { return operations; }
        public void setOperations(List<String> operations) { this.operations = operations; }
        public String getCondition() { return condition; }
        public void setCondition(String condition) { this.condition = condition; }
        public List<String> getIncludeColumns() { return includeColumns; }
        public void setIncludeColumns(List<String> includeColumns) { this.includeColumns = includeColumns; }
        public List<String> getIgnoreColumns() { return ignoreColumns; }
        public void setIgnoreColumns(List<String> ignoreColumns) { this.ignoreColumns = ignoreColumns; }
        public String getPrimaryKey() { return primaryKey; }
        public void setPrimaryKey(String primaryKey) { this.primaryKey = primaryKey; }
        public Integer getMaxRows() { return maxRows; }
        public void setMaxRows(Integer maxRows) { this.maxRows = maxRows; }
        public List<String> getTargetKeys() { return targetKeys; }
        public void setTargetKeys(List<String> targetKeys) { this.targetKeys = targetKeys; }
        public Integer getPriority() { return priority; }
        public void setPriority(Integer priority) { this.priority = priority; }
        public Integer getItemPriority() { return itemPriority; }
        public void setItemPriority(Integer itemPriority) { this.itemPriority = itemPriority; }
        public Boolean getEnabled() { return enabled; }
        public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    }
}
