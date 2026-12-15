package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnapshotCompilerTest {
    private static AuditItem item(long id, String code) {
        AuditItem item = new AuditItem();
        item.setId(id);
        item.setItemCode(code);
        item.setPriority(10);
        return item;
    }

    private static AuditRule rule(long id, String code, long itemId, String tenantId) {
        AuditRule rule = new AuditRule();
        rule.setId(id);
        rule.setRuleCode(code);
        rule.setItemId(itemId);
        rule.setTenantId(tenantId);
        rule.setPriority(1);
        rule.setTargetType(AuditRule.TargetType.METHOD);
        rule.setConditionJson("{\"classPattern\":\"com.demo.*\"}");
        rule.setCollectJson("{}");
        return rule;
    }

    @Test
    void stableIdIsDeterministicAndPositive() {
        long a = SnapshotCompiler.stableId("item:A");
        long b = SnapshotCompiler.stableId("item:A");
        long c = SnapshotCompiler.stableId("item:B");
        assertEquals(a, b);
        assertNotEquals(a, c);
        assertTrue(a >= 0);
    }

    @Test
    void canonicalChangesWhenRevisionChanges() {
        AuditItem item = item(1L, "A");
        item.setRevision(1L);
        String first = SnapshotCompiler.canonicalItem(item);
        item.setRevision(2L);
        String second = SnapshotCompiler.canonicalItem(item);
        assertNotEquals(first, second);
    }

    @Test
    void tenantRulesOverrideCodedAndAppendUncoded() {
        AuditRule defaultRule = rule(1L, "R1", 10L, "");
        AuditRule override = rule(2L, "R1", 10L, "t1");
        override.setPriority(5);
        AuditRule appended = rule(3L, "T1", 10L, "t1");

        List<AuditRule> merged = SnapshotCompiler.tenantRules(
                Collections.singletonList(defaultRule),
                Collections.singletonMap("t1", Arrays.asList(override, appended)), "t1");

        assertEquals(2, merged.size());
        assertEquals(override, merged.get(0));
        assertEquals(appended, merged.get(1));

        List<AuditRule> fallback = SnapshotCompiler.tenantRules(
                Collections.singletonList(defaultRule),
                Collections.singletonMap("t1", Collections.singletonList(appended)), "t2");
        assertEquals(1, fallback.size());
        assertEquals(defaultRule, fallback.get(0));
    }

    @Test
    void validateRejectsOrphanRuleAndTenantItemMissing() {
        AuditRule orphan = rule(1L, "R1", 999L, "");
        org.junit.jupiter.api.Assertions.assertThrows(
                io.github.chad2li.audit.core.spi.AuditConfigException.class,
                () -> SnapshotCompiler.validate(new DefaultAuditSnapshot(1L,
                        Collections.singletonList(orphan),
                        Collections.<String, List<AuditRule>>emptyMap(),
                        Collections.singletonMap(1L, item(1L, "A")))));

        assertFalse(SnapshotCompiler.tenantItems(
                Collections.singletonMap(1L, item(1L, "A")), "t1").containsKey(2L));
    }
}
