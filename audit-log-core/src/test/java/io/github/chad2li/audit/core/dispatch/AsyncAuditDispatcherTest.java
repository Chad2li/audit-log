package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditFailureHandler;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.AuditStore;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsyncAuditDispatcherTest {
    @Test
    void shutdownDrainsAllEvents() {
        final List<AuditEvent> stored = Collections.synchronizedList(new ArrayList<AuditEvent>());
        AuditStore store = new AuditStore() {
            @Override public void write(List<AuditEvent> events) { stored.addAll(events); }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(100, 10, store, null, OverflowPolicy.BLOCK);
        for (int i = 0; i < 25; i++) {
            dispatcher.dispatch(new AuditEvent());
        }
        dispatcher.shutdown(3000);
        assertEquals(25, stored.size());
    }

    @Test
    void storeFailureGoesToFailureHandler() {
        final AtomicInteger failed = new AtomicInteger();
        AuditStore store = new AuditStore() {
            @Override public void write(List<AuditEvent> events) { throw new IllegalStateException("db down"); }
        };
        AuditFailureHandler handler = new AuditFailureHandler() {
            @Override public void handle(AuditEvent event, Throwable error) { failed.incrementAndGet(); }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(10, 1, store, handler, OverflowPolicy.BLOCK);
        dispatcher.dispatch(new AuditEvent());
        dispatcher.shutdown(3000);
        assertEquals(1, failed.get());
    }

    @Test
    void fullQueueTimesOutToFailureHandlerAndCountsRejection() throws Exception {
        final CountDownLatch storeStarted = new CountDownLatch(1);
        final CountDownLatch releaseStore = new CountDownLatch(1);
        AuditStore slowStore = new AuditStore() {
            @Override public void write(List<AuditEvent> events) {
                storeStarted.countDown();
                try {
                    releaseStore.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        final List<AuditEvent> deadLettered = Collections.synchronizedList(new ArrayList<AuditEvent>());
        AuditFailureHandler handler = new AuditFailureHandler() {
            @Override public void handle(AuditEvent event, Throwable error) { deadLettered.add(event); }
        };
        final AtomicInteger rejected = new AtomicInteger();
        AuditMetrics metrics = new AuditMetrics() {
            @Override public void increment(String name) {
                if ("audit.queue.rejected".equals(name)) {
                    rejected.incrementAndGet();
                }
            }
            @Override public void increment(String name, Map<String, String> tags) {
                increment(name);
            }
        };

        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(1, 1, slowStore, handler,
                OverflowPolicy.BLOCK, 50L, metrics);
        AuditEvent first = new AuditEvent();
        first.setEventId("first");
        AuditEvent queued = new AuditEvent();
        queued.setEventId("queued");
        AuditEvent rejectedEvent = new AuditEvent();
        rejectedEvent.setEventId("rejected");

        dispatcher.dispatch(first);
        assertTrue(storeStarted.await(2, TimeUnit.SECONDS));
        dispatcher.dispatch(queued);

        long start = System.currentTimeMillis();
        dispatcher.dispatch(rejectedEvent);
        long elapsed = System.currentTimeMillis() - start;

        assertTrue(elapsed < 2000, "dispatch must not block indefinitely");
        assertEquals(1, deadLettered.size());
        assertEquals("rejected", deadLettered.get(0).getEventId());
        assertEquals(1, rejected.get());

        releaseStore.countDown();
        dispatcher.shutdown(3000);
    }
}
