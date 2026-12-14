package io.github.chad2li.audit.core.match;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DbRuleMatcherTest {
    private AuditItem item(long id, String code, int priority) {
        AuditItem item = new AuditItem();
        item.setId(id); item.setItemCode(code); item.setPriority(priority); item.setEnabled(true);
        return item;
    }

    private AuditRule dbRule(long id, String code, long itemId, int priority, String table,
                             String operations, String collect) {
        AuditRule rule = new AuditRule();
        rule.setId(id); rule.setRuleCode(code); rule.setItemId(itemId); rule.setPriority(priority);
        rule.setTargetType(AuditRule.TargetType.DB);
        rule.setEnabled(true);
        rule.setConditionJson("{\"table\":\"" + table + "\""
                + (operations == null ? "" : ",\"operations\":" + operations) + "}");
        rule.setCollectJson(collect == null ? "{}" : collect);
        return rule;
    }

    private SnapshotManager manager(AuditSnapshot snapshot) {
        final AuditSnapshot fixed = snapshot;
        return new SnapshotManager(Collections.<AuditConfigSource>singletonList(new AuditConfigSource() {
            @Override public String name() { return "test"; }
            @Override public AuditSnapshot load() { return fixed; }
        }));
    }

    private CompiledSnapshot snapshot(List<AuditRule> rules, Map<Long, AuditItem> items) {
        return manager(new DefaultAuditSnapshot(1L, rules,
                Collections.<String, List<AuditRule>>emptyMap(), items)).current();
    }

    @Test
    void selectsBestRulePerItemAndSortsByItemPriorityThenCode() {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 100));
        items.put(20L, item(20, "B", 10));
        CompiledSnapshot s = snapshot(Arrays.asList(
                dbRule(1, "R1", 10, 100, "t_user", null, "{}"),
                dbRule(2, "R2", 10, 1, "t_user", null, "{\"maxRows\":5}"),
                dbRule(3, "R3", 20, 50, "t_user", "[\"UPDATE\"]", null)
        ), items);
        DbRuleMatcher matcher = new DbRuleMatcher(16, 100);

        List<DbRuleCandidate> candidates = matcher.candidates(s, "", "t_user", "UPDATE");
        assertEquals(2, candidates.size());
        assertEquals("B", candidates.get(0).item().getItemCode());
        assertEquals("R3", candidates.get(0).rule().getRuleCode());
        assertEquals("R2", candidates.get(1).rule().getRuleCode());
        assertEquals(5, candidates.get(1).maxRows());

        List<DbRuleCandidate> inserts = matcher.candidates(s, "", "t_user", "INSERT");
        assertEquals(1, inserts.size());
        assertEquals("R2", inserts.get(0).rule().getRuleCode());
        assertEquals(0, matcher.candidates(s, "", "t_other", "UPDATE").size());
    }

    @Test
    void defaultMaxRowsAndClampApply() {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 1));
        CompiledSnapshot s = snapshot(Collections.singletonList(
                dbRule(1, "R1", 10, 1, "t_user", null, null)), items);
        assertEquals(300, new DbRuleMatcher(16, 300).candidates(s, "", "t_user", "UPDATE").get(0).maxRows());

        CompiledSnapshot clamped = snapshot(Collections.singletonList(
                dbRule(1, "R1", 10, 1, "t_user", null, "{\"maxRows\":99999}")), items);
        assertEquals(10000, new DbRuleMatcher(16, 100).candidates(clamped, "", "t_user", "UPDATE").get(0).maxRows());
    }

    @Test
    void cacheInvalidatesOnSnapshotChangeAndEvicts() {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 1));
        CompiledSnapshot first = snapshot(Collections.singletonList(
                dbRule(1, "R1", 10, 1, "t_user", null, null)), items);
        DbRuleMatcher matcher = new DbRuleMatcher(1, 100);
        assertSame(matcher.candidates(first, "", "t_user", "UPDATE"),
                matcher.candidates(first, "", "t_user", "UPDATE"));

        CompiledSnapshot second = snapshot(Collections.singletonList(
                dbRule(1, "R1", 10, 1, "t_other", null, null)), items);
        assertEquals(0, matcher.candidates(second, "", "t_user", "UPDATE").size());
        assertEquals(1, matcher.candidates(second, "", "t_other", "UPDATE").size());
    }

    @Test
    void tenantOverrideCreatesIndependentCandidates() {
        AuditItem globalItem = item(10, "GLOBAL", 100);
        AuditItem tenantItem = item(20, "TENANT", 10);
        tenantItem.setTenantId("t1");
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        items.put(10L, globalItem);
        items.put(20L, tenantItem);
        AuditRule global = dbRule(1, "R1", 10, 1, "t_user", null, null);
        AuditRule tenant = dbRule(2, "R1", 20, 1, "t_user", null, null);
        tenant.setTenantId("t1");
        Map<String, List<AuditRule>> tenantRules = new HashMap<String, List<AuditRule>>();
        tenantRules.put("t1", Collections.singletonList(tenant));
        CompiledSnapshot s = manager(new DefaultAuditSnapshot(1L, Collections.singletonList(global),
                tenantRules, items)).current();
        DbRuleMatcher matcher = new DbRuleMatcher(16, 100);
        assertEquals("GLOBAL", matcher.candidates(s, "", "t_user", "UPDATE").get(0).item().getItemCode());
        assertEquals("TENANT", matcher.candidates(s, "t1", "t_user", "UPDATE").get(0).item().getItemCode());
    }
}
