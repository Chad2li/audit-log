package io.github.chad2li.audit.config.annotation;

import io.github.chad2li.audit.core.config.RuleConfigParser;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PropertiesAuditConfigSourceTest {
    private PropertiesAuditConfigSource.TableRule tableRule() {
        PropertiesAuditConfigSource.TableRule rule = new PropertiesAuditConfigSource.TableRule();
        rule.setTable("t_user");
        rule.setItemCode("USER_CHANGE");
        rule.setModule("user");
        rule.setTitle("'用户变更'");
        rule.setContent("'用户：' + #collect['update']['name']");
        rule.setOperations(Arrays.asList("UPDATE", "DELETE"));
        rule.setCondition("#changed['status'] != null");
        rule.setIncludeColumns(Arrays.asList("id", "name"));
        rule.setIgnoreColumns(Collections.singletonList("phone"));
        rule.setPrimaryKey("id");
        rule.setMaxRows(50);
        rule.setTargetKeys(Arrays.asList("id", "user_code"));
        rule.setPriority(5);
        rule.setItemPriority(10);
        rule.setEnabled(Boolean.TRUE);
        return rule;
    }

    @Test
    void buildsDbRuleAndSyntheticItem() {
        PropertiesAuditConfigSource source = new PropertiesAuditConfigSource(tableRule());
        assertEquals(50, source.order());
        AuditSnapshot snapshot = source.load();
        assertEquals(1, snapshot.defaultRules().size());
        assertEquals(1, snapshot.items().size());
        AuditRule rule = snapshot.defaultRules().get(0);
        assertEquals(AuditRule.TargetType.DB, rule.getTargetType());
        assertEquals("", rule.getTenantId());
        assertEquals("USER_CHANGE_T_USER", rule.getRuleCode());
        assertEquals(5, rule.getPriority());
        assertNotNull(rule.getRevision());

        AuditItem item = snapshot.items().get(rule.getItemId());
        assertEquals("USER_CHANGE", item.getItemCode());
        assertEquals("user", item.getModule());
        assertEquals(10, item.getPriority());
        assertTrue(item.isEnabled());

        DbRuleConfig db = RuleConfigParser.parseDb(rule);
        assertEquals("t_user", db.getTable());
        assertTrue(db.accepts("UPDATE"));
        assertTrue(!db.accepts("INSERT"));
        assertEquals("#changed['status'] != null", db.getCondition());
        DbCollectConfig collect = RuleConfigParser.parseDbCollect(rule);
        assertEquals(Integer.valueOf(50), collect.getMaxRows());
        assertEquals("id", collect.getPrimaryKey());
        assertEquals(Arrays.asList("id", "user_code"), collect.getTargetKeys());
    }

    @Test
    void supportsCustomRuleCodeAndDefaults() {
        PropertiesAuditConfigSource.TableRule rule = new PropertiesAuditConfigSource.TableRule();
        rule.setTable("t_log");
        rule.setItemCode("LOG");
        rule.setRuleCode("custom_log");
        AuditSnapshot snapshot = new PropertiesAuditConfigSource(rule).load();
        AuditRule auditRule = snapshot.defaultRules().get(0);
        assertEquals("custom_log", auditRule.getRuleCode());
        assertTrue(auditRule.isEnabled());
        DbRuleConfig db = RuleConfigParser.parseDb(auditRule);
        assertEquals(3, db.getOperations().size());
        DbCollectConfig collect = RuleConfigParser.parseDbCollect(auditRule);
        assertEquals("id", collect.getPrimaryKey());
        assertTrue(collect.getMaxRows() == null);
        AuditItem item = snapshot.items().get(auditRule.getItemId());
        assertEquals(100, item.getPriority());
    }

    @Test
    void rejectsMissingTableOrItemCodeAndInvalidOperations() {
        assertThrows(AuditConfigException.class,
                () -> new PropertiesAuditConfigSource(new PropertiesAuditConfigSource.TableRule()).load());
        PropertiesAuditConfigSource.TableRule noItem = new PropertiesAuditConfigSource.TableRule();
        noItem.setTable("t_user");
        assertThrows(AuditConfigException.class,
                () -> new PropertiesAuditConfigSource(noItem).load());
        PropertiesAuditConfigSource.TableRule badOps = tableRule();
        badOps.setOperations(Collections.singletonList("SELECT"));
        assertThrows(AuditConfigException.class,
                () -> new PropertiesAuditConfigSource(badOps).load());
        PropertiesAuditConfigSource.TableRule emptyOps = tableRule();
        emptyOps.setOperations(Collections.<String>emptyList());
        assertThrows(AuditConfigException.class,
                () -> new PropertiesAuditConfigSource(emptyOps).load());
    }
}
