package io.github.chad2li.audit.core.match;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class RuleMatcherCacheTest {
    private final MutableSource source = new MutableSource();
    private final SnapshotManager manager = new SnapshotManager(
            Collections.<AuditConfigSource>singletonList(source));
    private final RuleMatcher matcher = new RuleMatcher();

    private static AuditSnapshot snapshot(String itemCode, int priority) {
        AuditItem item = new AuditItem();
        item.setId(10L);
        item.setItemCode(itemCode);
        item.setPriority(priority);
        item.setEnabled(true);
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        items.put(10L, item);

        AuditRule rule = new AuditRule();
        rule.setId(1L);
        rule.setRuleCode("R1");
        rule.setItemId(10L);
        rule.setPriority(1);
        rule.setTargetType(AuditRule.TargetType.METHOD);
        rule.setConditionJson("{\"classPattern\":\"com.demo.*Service\",\"methodPattern\":\"update*\"}");
        rule.setEnabled(true);
        return new DefaultAuditSnapshot(1L, Collections.singletonList(rule),
                Collections.<String, List<AuditRule>>emptyMap(), items);
    }

    private static MethodInfo method() {
        MethodInfo method = new MethodInfo();
        method.setClassName("com.demo.UserService");
        method.setMethodName("updateName");
        method.setReturnTypeName("void");
        return method;
    }

    @Test
    void repeatedCallsScanRulesOnlyOnce() {
        matcher.candidates(manager.current(), "", method());
        matcher.candidates(manager.current(), "", method());
        matcher.candidates(manager.current(), "", method());
        assertEquals(1L, matcher.evaluationCount());
    }

    @Test
    void snapshotContentChangeClearsCandidatesAndRescans() {
        assertEquals("A", matcher.candidates(manager.current(), "", method()).get(0).item().getItemCode());

        source.snapshot = snapshot("B", 1);
        manager.refresh();

        assertEquals("B", matcher.candidates(manager.current(), "", method()).get(0).item().getItemCode());
        assertEquals(2L, matcher.evaluationCount());
    }

    @Test
    void unchangedRefreshReusesSnapshotAndKeepsCache() {
        CompiledSnapshot before = manager.current();
        matcher.candidates(before, "", method());

        manager.refresh();

        assertSame(before, manager.current());
        matcher.candidates(manager.current(), "", method());
        assertEquals(1L, matcher.evaluationCount());
    }

    @Test
    void tenantIsPartOfCacheKey() {
        matcher.candidates(manager.current(), "t1", method());
        matcher.candidates(manager.current(), "t2", method());
        assertEquals(2L, matcher.evaluationCount());
    }

    @Test
    void cacheEvictsBeyondCapacity() {
        RuleMatcher bounded = new RuleMatcher(2);
        CompiledSnapshot snapshot = manager.current();
        for (int i = 0; i < 3; i++) {
            MethodInfo method = method();
            method.setMethodName("update" + i);
            bounded.candidates(snapshot, "", method);
        }
        assertEquals(3L, bounded.evaluationCount());
        MethodInfo first = method();
        first.setMethodName("update0");
        bounded.candidates(snapshot, "", first);
        assertEquals(4L, bounded.evaluationCount());
    }

    private static final class MutableSource implements AuditConfigSource {
        private volatile AuditSnapshot snapshot = snapshot("A", 1);

        @Override public String name() { return "mutable"; }
        @Override public AuditSnapshot load() { return snapshot; }
        @Override public boolean refreshable() { return true; }
    }
}
