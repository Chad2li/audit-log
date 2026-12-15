package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class SnapshotManagerTest {
    private static AuditSnapshot snapshot(String itemCode, long revision) {
        return snapshot(itemCode, revision, Collections.<String, List<AuditRule>>emptyMap());
    }

    private static AuditSnapshot snapshot(String itemCode, long revision,
                                          Map<String, List<AuditRule>> tenantRules) {
        AuditItem item = new AuditItem();
        item.setId(10L);
        item.setItemCode(itemCode);
        item.setEnabled(true);
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        items.put(10L, item);

        AuditRule rule = new AuditRule();
        rule.setId(1L);
        rule.setRuleCode("R1");
        rule.setItemId(10L);
        rule.setTargetType(AuditRule.TargetType.METHOD);
        rule.setConditionJson("{\"classPattern\":\"com.demo.*Service\"}");
        rule.setEnabled(true);
        return new DefaultAuditSnapshot(revision, Collections.singletonList(rule), tenantRules, items);
    }

    private static SnapshotManager manager(AuditConfigSource source) {
        return new SnapshotManager(Collections.singletonList(source));
    }

    @Test
    void sameContentProducesSameRevisionAcrossInstances() {
        SnapshotManager first = manager(new MutableSource(snapshot("A", 1L)));
        SnapshotManager second = manager(new MutableSource(snapshot("A", 999L)));

        assertEquals(first.current().contentHash(), second.current().contentHash());
        assertEquals(first.current().revision(), second.current().revision());
    }

    @Test
    void behaviorChangeChangesRevision() {
        MutableSource source = new MutableSource(snapshot("A", 1L));
        SnapshotManager manager = manager(source);
        long before = manager.current().revision();

        source.snapshot = snapshot("B", 1L);
        manager.refresh();

        assertNotEquals(before, manager.current().revision());
    }

    @Test
    void unchangedRefreshKeepsSnapshotInstance() {
        SnapshotManager manager = manager(new MutableSource(snapshot("A", 1L)));
        CompiledSnapshot before = manager.current();

        manager.refresh();

        assertSame(before, manager.current());
    }

    @Test
    void ruleOrItemRevisionChangeRebuildsSnapshot() {
        AuditSnapshot initial = snapshot("A", 1L);
        MutableSource source = new MutableSource(initial);
        SnapshotManager manager = manager(source);
        CompiledSnapshot before = manager.current();

        AuditSnapshot revised = snapshot("A", 1L);
        revised.defaultRules().get(0).setRevision(7L);
        source.snapshot = revised;
        manager.refresh();

        assertNotEquals(before.contentHash(), manager.current().contentHash());
        assertNotEquals(before.revision(), manager.current().revision());
        assertEquals(7L, manager.current().defaultRules().get(0).getRevision());
    }

    @Test
    void itemRevisionChangeRebuildsSnapshot() {
        AuditSnapshot initial = snapshot("A", 1L);
        MutableSource source = new MutableSource(initial);
        SnapshotManager manager = manager(source);
        CompiledSnapshot before = manager.current();

        AuditSnapshot revised = snapshot("A", 1L);
        revised.items().get(10L).setRevision(9L);
        source.snapshot = revised;
        manager.refresh();

        assertNotEquals(before.contentHash(), manager.current().contentHash());
        assertEquals(9L, manager.current().items().get(10L).getRevision());
    }

    @Test
    void tenantViewsAreBounded() {
        Map<String, List<AuditRule>> tenantRules = new LinkedHashMap<String, List<AuditRule>>();
        for (String tenant : new String[]{"t1", "t2", "t3"}) {
            AuditRule rule = new AuditRule();
            rule.setId(100L + tenant.charAt(1));
            rule.setRuleCode("R-" + tenant);
            rule.setItemId(10L);
            rule.setTargetType(AuditRule.TargetType.METHOD);
            rule.setConditionJson("{\"classPattern\":\"com.demo.*Service\"}");
            tenantRules.put(tenant, Collections.singletonList(rule));
        }
        SnapshotManager manager = new SnapshotManager(Collections.<AuditConfigSource>singletonList(
                new MutableSource(snapshot("A", 1L, tenantRules))), 2);

        CompiledSnapshot current = manager.current();
        current.forTenant("t1");
        current.forTenant("t2");
        assertEquals(2, current.tenantViewCount());

        current.forTenant("t3");
        assertEquals(2, current.tenantViewCount());
    }

    private static final class MutableSource implements AuditConfigSource {
        private volatile AuditSnapshot snapshot;

        private MutableSource(AuditSnapshot snapshot) {
            this.snapshot = snapshot;
        }

        @Override public String name() { return "mutable"; }
        @Override public AuditSnapshot load() { return snapshot; }
        @Override public boolean refreshable() { return true; }
    }
}
