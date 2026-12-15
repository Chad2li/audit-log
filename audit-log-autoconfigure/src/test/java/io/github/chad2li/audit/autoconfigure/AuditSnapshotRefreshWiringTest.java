package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.storage.db.JdbcAuditStorageAutoConfiguration;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotRefresher;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditSnapshotRefreshWiringTest {

    private static final class CountingSource implements AuditConfigSource {
        final AtomicInteger refreshes = new AtomicInteger();
        final CountDownLatch refreshed = new CountDownLatch(1);

        @Override public String name() { return "counting"; }
        @Override public boolean refreshable() { return true; }
        @Override public void refresh() {
            refreshes.incrementAndGet();
            refreshed.countDown();
        }
        @Override public AuditSnapshot load() {
            return new DefaultAuditSnapshot(0L, Collections.emptyList(), Collections.emptyMap(),
                    Collections.emptyMap());
        }
    }

    private static AnnotationConfigApplicationContext context(String interval) {
        Map<String, Object> props = new HashMap<String, Object>();
        props.put("audit.enabled", "true");
        props.put("audit.base-packages", "io.github.chad2li.audit.testfixture");
        props.put("audit.async", "false");
        props.put("audit.dead-letter.path", "target/test-dead-letter.log");
        if (interval != null) {
            props.put("audit.refresh-interval-millis", interval);
        }
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        ctx.register(AuditCoreAutoConfiguration.class, AuditStorageAutoConfiguration.class,
                JdbcAuditStorageAutoConfiguration.class);
        return ctx;
    }

    @Test
    void refresherBeanCallsRefreshableSource() {
        AnnotationConfigApplicationContext ctx = context(null);
        CountingSource source = new CountingSource();
        ctx.registerBean("countingSource", AuditConfigSource.class, () -> source);
        ctx.registerBean("jdbc", org.springframework.jdbc.core.JdbcTemplate.class,
                () -> AuditStoreSelectionTest.h2Jdbc("refresh_wiring"));
        ctx.refresh();
        try {
            AuditCoreAutoConfiguration.AuditSnapshotRefreshScheduler scheduler =
                    ctx.getBean(AuditCoreAutoConfiguration.AuditSnapshotRefreshScheduler.class);
            assertFalse(scheduler.isScheduled());
            assertEquals(0, source.refreshes.get());
            SnapshotRefresher refresher = ctx.getBean(SnapshotRefresher.class);
            refresher.refresh();
            assertEquals(1, source.refreshes.get());
        } finally {
            ctx.close();
        }
    }

    @Test
    void schedulerRefreshesWhenIntervalConfigured() throws Exception {
        AnnotationConfigApplicationContext ctx = context("20");
        CountingSource source = new CountingSource();
        ctx.registerBean("countingSource", AuditConfigSource.class, () -> source);
        ctx.registerBean("jdbc", org.springframework.jdbc.core.JdbcTemplate.class,
                () -> AuditStoreSelectionTest.h2Jdbc("refresh_scheduler"));
        ctx.refresh();
        try {
            AuditCoreAutoConfiguration.AuditSnapshotRefreshScheduler scheduler =
                    ctx.getBean(AuditCoreAutoConfiguration.AuditSnapshotRefreshScheduler.class);
            assertTrue(scheduler.isScheduled());
            assertTrue(source.refreshed.await(3, TimeUnit.SECONDS));
            assertTrue(source.refreshes.get() >= 1);
        } finally {
            ctx.close();
        }
    }
}
