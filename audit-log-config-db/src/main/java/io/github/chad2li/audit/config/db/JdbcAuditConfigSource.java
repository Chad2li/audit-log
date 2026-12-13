package io.github.chad2li.audit.config.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class JdbcAuditConfigSource implements AuditConfigSource {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

    public JdbcAuditConfigSource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override public String name() { return "db"; }
    @Override public int order() { return 100; }
    @Override public boolean refreshable() { return true; }
    @Override public void refresh() { }

    @Override
    public AuditSnapshot load() {
        try {
            Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
            final long[] revision = new long[]{0L};
            List<AuditItem> itemList = jdbc.query(
                    "SELECT id, tenant_id, priority, item_code, module, title_spel, content_spel, remark, enabled, revision " +
                            "FROM audit_item WHERE deleted = 0",
                    new RowMapper<AuditItem>() {
                        @Override public AuditItem mapRow(ResultSet rs, int rowNum) throws SQLException {
                            AuditItem item = new AuditItem();
                            item.setId(rs.getLong("id"));
                            item.setTenantId(rs.getString("tenant_id"));
                            item.setPriority(rs.getInt("priority"));
                            item.setItemCode(rs.getString("item_code"));
                            item.setModule(rs.getString("module"));
                            item.setTitleSpel(rs.getString("title_spel"));
                            item.setContentSpel(rs.getString("content_spel"));
                            item.setRemark(rs.getString("remark"));
                            item.setEnabled(rs.getInt("enabled") == 1);
                            item.setRevision(rs.getLong("revision"));
                            revision[0] = Math.max(revision[0], item.getRevision());
                            return item;
                        }
                    });
            for (AuditItem item : itemList) {
                items.put(item.getId(), item);
            }

            List<AuditRule> rules = jdbc.query(
                    "SELECT id, tenant_id, rule_code, item_id, priority, target_type, class_pattern, method_pattern, " +
                            "annotation_pattern, args_type_patterns, return_type_pattern, exclude_pattern, " +
                            "condition_spel_before, condition_spel_after, collect_json, enabled, revision " +
                            "FROM audit_rule WHERE deleted = 0",
                    new RowMapper<AuditRule>() {
                        @Override public AuditRule mapRow(ResultSet rs, int rowNum) throws SQLException {
                            AuditRule rule = new AuditRule();
                            long id = rs.getLong("id");
                            String ruleCode = rs.getString("rule_code");
                            rule.setId(id);
                            rule.setTenantId(rs.getString("tenant_id"));
                            rule.setRuleCode(ruleCode);
                            rule.setItemId(rs.getLong("item_id"));
                            rule.setPriority(rs.getInt("priority"));
                            String targetType = rs.getString("target_type");
                            try {
                                rule.setTargetType(AuditRule.TargetType.valueOf(targetType));
                            } catch (RuntimeException e) {
                                throw new AuditConfigException("invalid target_type for audit_rule, id=" + id
                                        + ", rule_code=" + ruleCode + ", value=" + targetType, e);
                            }
                            rule.setClassPattern(rs.getString("class_pattern"));
                            rule.setMethodPattern(rs.getString("method_pattern"));
                            rule.setAnnotationPattern(rs.getString("annotation_pattern"));
                            rule.setArgsTypePatterns(parseList(rs.getString("args_type_patterns"), id, ruleCode));
                            rule.setReturnTypePattern(rs.getString("return_type_pattern"));
                            rule.setExcludePattern(rs.getString("exclude_pattern"));
                            rule.setConditionSpelBefore(rs.getString("condition_spel_before"));
                            rule.setConditionSpelAfter(rs.getString("condition_spel_after"));
                            rule.setCollectJson(rs.getString("collect_json"));
                            rule.setEnabled(rs.getInt("enabled") == 1);
                            rule.setRevision(rs.getLong("revision"));
                            revision[0] = Math.max(revision[0], rule.getRevision());
                            return rule;
                        }
                    });

            List<AuditRule> defaultRules = new ArrayList<AuditRule>();
            Map<String, List<AuditRule>> tenantRules = new LinkedHashMap<String, List<AuditRule>>();
            for (AuditRule rule : rules) {
                if (rule.getTenantId() == null || rule.getTenantId().isEmpty()) {
                    defaultRules.add(rule);
                } else {
                    List<AuditRule> list = tenantRules.get(rule.getTenantId());
                    if (list == null) {
                        list = new ArrayList<AuditRule>();
                        tenantRules.put(rule.getTenantId(), list);
                    }
                    list.add(rule);
                }
            }
            return new DefaultAuditSnapshot(revision[0], defaultRules, tenantRules, items);
        } catch (RuntimeException e) {
            if (e instanceof AuditConfigException) {
                throw e;
            }
            throw new AuditConfigException("load audit config from db failed", e);
        }
    }

    private List<String> parseList(String json, long id, String ruleCode) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            return mapper.readValue(json, List.class);
        } catch (Exception e) {
            throw new AuditConfigException("invalid args_type_patterns for audit_rule, id=" + id
                    + ", rule_code=" + ruleCode + ", value=" + json, e);
        }
    }
}
