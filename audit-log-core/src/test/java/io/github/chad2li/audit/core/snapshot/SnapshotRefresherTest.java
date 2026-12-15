package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnapshotRefresherTest {
    private static AuditSnapshot snapshot(int priority) {
        AuditItem item = new AuditItem();
        item.setId(1L);
        item.setItemCode("A");
        item.setPriority(priority);
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        items.put(1L, item);
        AuditRule rule = new AuditRule();
        rule.setId(1L);
        rule.setRuleCode("R");
        rule.setItemId(1L);
        rule.setTargetType(AuditRule.TargetType.METHOD);
        rule.setConditionJson("{\"classPattern\":\"com.demo.*\"}");
        return new DefaultAuditSnapshot(1L, Collections.singletonList(rule),
                Collections.<String, List<AuditRule>>emptyMap(), items);
    }

    private static final class Source implements AuditConfigSource {
        volatile AuditSnapshot current = snapshot(1);
        volatile int priority = 1;
        final AtomicInteger refreshes = new AtomicInteger();
        CountDownLatch entered;
        CountDownLatch release;

        @Override public String name() { return "src"; }
        @Override public AuditSnapshot load() { return current; }
        @Override public boolean refreshable() { return true; }
        @Override public void refresh() {
            refreshes.incrementAndGet();
            if (entered != null) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            current = snapshot(priority);
        }
    }

    @Test
    void refreshTracksChangeVersionMetricsAndHooks() {
        Source source = new Source();
        source.priority = 2;
        SnapshotManager manager = new SnapshotManager(Collections.<AuditConfigSource>singletonList(source));
        final List<String> metrics = new ArrayList<String>();
        SnapshotRefresher refresher = new SnapshotRefresher(manager,
                Collections.<AuditConfigSource>singletonList(source), new AuditMetrics() {
                    @Override public void increment(String name) { metrics.add(name); }
                });
        final AtomicInteger before = new AtomicInteger();
        final List<SnapshotManager.RefreshResult> after = new ArrayList<SnapshotManager.RefreshResult>();
        refresher.addHook(new SnapshotRefresher.Hook() {
            @Override public void beforeRefresh() { before.incrementAndGet(); }
            @Override public void afterRefresh(SnapshotManager.RefreshResult result) { after.add(result); }
        });
        refresher.addHook(new SnapshotRefresher.Hook() {
            @Override public void beforeRefresh() { throw new IllegalStateException("hook boom"); }
            @Override public void afterRefresh(SnapshotManager.RefreshResult result) {
                throw new IllegalStateException("after boom");
            }
        });

        SnapshotManager.RefreshResult first = refresher.refresh();
        assertTrue(first.isChanged());
        assertEquals(1L, refresher.refreshVersion());
        assertEquals(1, before.get());
        assertEquals(1, after.size());
        assertTrue(metrics.contains("audit.snapshot.refresh"));
        assertTrue(metrics.contains("audit.snapshot.changed"));
        assertEquals(1, source.refreshes.get());

        SnapshotManager.RefreshResult second = refresher.refresh();
        assertFalse(second.isChanged());
        assertEquals(1L, refresher.refreshVersion());
    }

    @Test
    void concurrentRefreshIsSingleFlight() throws Exception {
        final Source source = new Source();
        source.priority = 2;
        source.entered = new CountDownLatch(1);
        source.release = new CountDownLatch(1);
        SnapshotManager manager = new SnapshotManager(Collections.<AuditConfigSource>singletonList(source));
        final SnapshotRefresher refresher = new SnapshotRefresher(manager,
                Collections.<AuditConfigSource>singletonList(source), null);
        final AtomicInteger completed = new AtomicInteger();
        Thread first = new Thread(new Runnable() {
            @Override public void run() {
                refresher.refresh();
                completed.incrementAndGet();
            }
        });
        Thread second = new Thread(new Runnable() {
            @Override public void run() {
                refresher.refresh();
                completed.incrementAndGet();
            }
        });
        first.start();
        assertTrue(source.entered.await(5, TimeUnit.SECONDS));
        second.start();
        Thread.sleep(100L);
        source.release.countDown();
        first.join(5000);
        second.join(5000);
        assertEquals(1, source.refreshes.get());
        assertEquals(2, completed.get());
    }
}
