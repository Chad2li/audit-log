package io.github.chad2li.audit.core.spi;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditCleanupSchedulerTest {
    @Test
    void runOnceDelegatesAndReturnsResult() {
        final CleanResult expected = new CleanResult(3, 1, false);
        final AtomicInteger calls = new AtomicInteger();
        AuditCleaner cleaner = new AuditCleaner() {
            @Override public CleanResult cleanExpired() {
                calls.incrementAndGet();
                return expected;
            }
            @Override public CleanResult cleanBefore(long epochMillis, int batchSize) {
                return new CleanResult(0, 0, false);
            }
        };
        AuditCleanupScheduler scheduler = new AuditCleanupScheduler(cleaner, 60000L);

        assertSame(expected, scheduler.runOnce());
        assertEquals(1, calls.get());
    }

    @Test
    void failureIsIsolatedAndNextRunStillWorks() {
        final AtomicInteger calls = new AtomicInteger();
        AuditCleaner cleaner = new AuditCleaner() {
            @Override public CleanResult cleanExpired() {
                if (calls.incrementAndGet() == 1) {
                    throw new IllegalStateException("boom");
                }
                return new CleanResult(1, 1, false);
            }
            @Override public CleanResult cleanBefore(long epochMillis, int batchSize) {
                return new CleanResult(0, 0, false);
            }
        };
        AuditCleanupScheduler scheduler = new AuditCleanupScheduler(cleaner, 60000L);

        assertNull(scheduler.runOnce());
        assertEquals(1, scheduler.runOnce().getDeleted());
    }

    @Test
    void concurrentRunIsSkipped() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        AuditCleaner cleaner = new AuditCleaner() {
            @Override public CleanResult cleanExpired() {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new CleanResult(0, 0, false);
            }
            @Override public CleanResult cleanBefore(long epochMillis, int batchSize) {
                return new CleanResult(0, 0, false);
            }
        };
        final AuditCleanupScheduler scheduler = new AuditCleanupScheduler(cleaner, 60000L);
        Thread worker = new Thread(new Runnable() {
            @Override public void run() {
                scheduler.runOnce();
            }
        });
        worker.start();
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertNull(scheduler.runOnce());
        release.countDown();
        worker.join(5000);
    }

    @Test
    void rejectsNonPositiveInterval() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AuditCleanupScheduler(new AuditCleaner() {
                    @Override public CleanResult cleanExpired() {
                        return new CleanResult(0, 0, false);
                    }
                    @Override public CleanResult cleanBefore(long epochMillis, int batchSize) {
                        return new CleanResult(0, 0, false);
                    }
                }, 0L));
    }
}
