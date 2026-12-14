package io.github.chad2li.audit.core.config;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleConfigParserTest {
    private AuditRule rule(String conditionJson, String collectJson) {
        AuditRule rule = new AuditRule();
        rule.setId(1L);
        rule.setRuleCode("R1");
        rule.setItemId(1L);
        rule.setConditionJson(conditionJson);
        rule.setCollectJson(collectJson);
        return rule;
    }

    private AuditRule dbRule(String conditionJson, String collectJson) {
        AuditRule rule = rule(conditionJson, collectJson);
        rule.setTargetType(AuditRule.TargetType.DB);
        return rule;
    }

    @Test
    void parsesMethodAndDbConfigs() {
        AuditRule method = rule("{\"classPattern\":\"com.foo..*Service\",\"methodPattern\":\"update*\","
                + "\"argsTypePatterns\":[\"java.lang.Long\"],\"condition\":\"#result != null\"}", "{}");
        assertEquals("com.foo..*Service", RuleConfigParser.parseMethod(method).getClassPattern());
        RuleConfigParser.validateMethodCollect(method);

        AuditRule db = dbRule("{\"table\":\"t_user\",\"operations\":[\"UPDATE\",\"DELETE\"],"
                + "\"condition\":\"#changed['status'] != null\"}",
                "{\"includeColumns\":[\"id\",\"name\"],\"ignoreColumns\":[\"name\"],"
                        + "\"primaryKey\":\"id\",\"maxRows\":20,\"targetKeys\":[\"id\",\"name\"]}");
        DbRuleConfig dbConfig = RuleConfigParser.parseDb(db);
        assertEquals("t_user", dbConfig.getTable());
        assertTrue(dbConfig.accepts(DbRuleConfig.UPDATE));
        assertTrue(!dbConfig.accepts(DbRuleConfig.INSERT));
        DbCollectConfig collect = RuleConfigParser.parseDbCollect(db);
        assertEquals(Integer.valueOf(20), collect.getMaxRows());
        assertEquals(Arrays.asList("id", "name"), collect.getTargetKeys());
        assertTrue(!collect.includes("name"));
    }

    @Test
    void dbOperationDefaultsToAllAndRejectsEmptyOrUnknown() {
        AuditRule defaults = dbRule("{\"table\":\"t_user\"}", "{}");
        assertEquals(3, RuleConfigParser.parseDb(defaults).getOperations().size());
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDb(dbRule("{\"table\":\"t_user\",\"operations\":[]}", "{}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDb(dbRule("{\"table\":\"t_user\",\"operations\":[\"SELECT\"]}", "{}")));
    }

    @Test
    void rejectsMissingTableUnknownKeysAndBadSpel() {
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDb(dbRule("{\"operations\":[\"UPDATE\"]}", "{}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDb(dbRule("{\"table\":\"t_user\",\"extra\":1}", "{}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDb(dbRule("{\"table\":\"t_user\",\"condition\":\"#a ==\"}", "{}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseMethod(rule("{\"classPattern\":\"A\",\"condition\":\"#a ==\"}", "{}")));
        // 仅 methodPattern 是合法的（class/method/annotation 至少一个非空）
        assertTrue(RuleConfigParser.parseMethod(rule("{\"methodPattern\":\"update*\"}", "{}")) != null);
    }

    @Test
    void methodCollectRejectsDbLogAndValidatesTargetKeys() {
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.validateMethodCollect(
                        rule("{\"classPattern\":\"A\"}", "{\"dbLog\":{}}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.validateMethodCollect(
                        rule("{\"classPattern\":\"A\"}", "{\"targetKeys\":[\"id\"]}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.validateMethodCollect(
                        rule("{\"classPattern\":\"A\"}", "{\"targetKeys\":{\"id\":\"#bad[\"}}")));
    }

    @Test
    void dbCollectRejectsUnknownKeysMaskAndInvalidMaxRows() {
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDbCollect(
                        dbRule("{\"table\":\"t_user\"}", "{\"maskColumns\":{\"phone\":\"PHONE\"}}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDbCollect(dbRule("{\"table\":\"t_user\"}", "{\"maxRows\":0}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDbCollect(dbRule("{\"table\":\"t_user\"}", "{\"maxRows\":\"10\"}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDbCollect(dbRule("{\"table\":\"t_user\"}", "{\"targetKeys\":[]}")));
        assertThrows(AuditConfigException.class,
                () -> RuleConfigParser.parseDbCollect(dbRule("{\"table\":\"t_user\"}", "{\"primaryKey\":123}")));
        DbCollectConfig clamped = RuleConfigParser.parseDbCollect(
                dbRule("{\"table\":\"t_user\"}", "{\"maxRows\":100000}"));
        assertEquals(Integer.valueOf(10000), clamped.getMaxRows());
    }

    @Test
    void compiledSnapshotFailsFastOnPrimaryKeyConflict() {
        AuditItem item = new AuditItem();
        item.setId(1L);
        item.setItemCode("A");
        item.setEnabled(true);
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        AuditRule first = dbRule("{\"table\":\"t_user\"}", "{\"primaryKey\":\"id\",\"maxRows\":10}");
        first.setRuleCode("R1");
        first.setItemId(1L);
        AuditRule second = dbRule("{\"table\":\"t_user\"}", "{\"primaryKey\":\"uid\"}");
        second.setId(2L);
        second.setRuleCode("R2");
        second.setItemId(2L);
        AuditItem item2 = new AuditItem();
        item2.setId(2L);
        item2.setItemCode("B");
        item2.setEnabled(true);
        items.put(2L, item2);
        DefaultAuditSnapshot snapshot = new DefaultAuditSnapshot(1L, Arrays.asList(first, second),
                Collections.<String, List<AuditRule>>emptyMap(), items);
        assertThrows(AuditConfigException.class, () -> new CompiledSnapshot(snapshot, "hash", 16));
    }
}
