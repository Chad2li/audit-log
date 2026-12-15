package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditExecutor;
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

    @Test
    void failureHandlerExceptionDoesNotStopConsumer() {
        final AtomicInteger attempts = new AtomicInteger();
        AuditStore failingStore = new AuditStore() {
            @Override public void write(List<AuditEvent> events) {
                attempts.incrementAndGet();
                throw new IllegalStateException("db down");
            }
        };
        AuditFailureHandler throwingHandler = new AuditFailureHandler() {
            @Override public void handle(AuditEvent event, Throwable error) {
                throw new IllegalStateException("dead letter unavailable");
            }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(10, 1, failingStore,
                throwingHandler, OverflowPolicy.BLOCK, 50L, null);

        dispatcher.dispatch(new AuditEvent());
        dispatcher.dispatch(new AuditEvent());
        dispatcher.shutdown(3000);

        assertTrue(attempts.get() >= 2, "consumer must survive a throwing failure handler");
    }

    @Test
    void storeErrorDoesNotStopConsumer() throws Exception {
        final CountDownLatch firstFailed = new CountDownLatch(1);
        final CountDownLatch secondStored = new CountDownLatch(1);
        AuditStore store = new AuditStore() {
            @Override public void write(List<AuditEvent> events) {
                for (AuditEvent event : events) {
                    if ("first".equals(event.getEventId())) {
                        throw new AssertionError("linkage failure");
                    }
                }
                secondStored.countDown();
            }
        };
        AuditFailureHandler handler = new AuditFailureHandler() {
            @Override public void handle(AuditEvent event, Throwable error) {
                if ("first".equals(event.getEventId())) {
                    firstFailed.countDown();
                }
            }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(10, 1, store, handler,
                OverflowPolicy.BLOCK, 50L, null);
        AuditEvent first = new AuditEvent();
        first.setEventId("first");
        AuditEvent second = new AuditEvent();
        second.setEventId("second");

        dispatcher.dispatch(first);
        assertTrue(firstFailed.await(2, TimeUnit.SECONDS), "store Error must reach failure handler");
        dispatcher.dispatch(second);
        assertTrue(secondStored.await(2, TimeUnit.SECONDS), "consumer must survive store Error");
        dispatcher.shutdown(3000);
    }

    @Test
    void failureHandlerErrorDoesNotStopConsumer() throws Exception {
        final CountDownLatch secondStored = new CountDownLatch(1);
        final CountDownLatch firstFailed = new CountDownLatch(1);
        AuditStore store = new AuditStore() {
            @Override public void write(List<AuditEvent> events) {
                for (AuditEvent event : events) {
                    if ("first".equals(event.getEventId())) {
                        throw new IllegalStateException("db down");
                    }
                }
                secondStored.countDown();
            }
        };
        AuditFailureHandler throwingHandler = new AuditFailureHandler() {
            @Override public void handle(AuditEvent event, Throwable error) {
                if ("first".equals(event.getEventId())) {
                    firstFailed.countDown();
                    throw new AssertionError("dead letter unavailable");
                }
            }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(10, 1, store, throwingHandler,
                OverflowPolicy.BLOCK, 50L, null);
        AuditEvent first = new AuditEvent();
        first.setEventId("first");
        AuditEvent second = new AuditEvent();
        second.setEventId("second");

        dispatcher.dispatch(first);
        assertTrue(firstFailed.await(2, TimeUnit.SECONDS), "failure handler must be invoked");
        dispatcher.dispatch(second);
        assertTrue(secondStored.await(2, TimeUnit.SECONDS), "consumer must survive failure handler Error");
        dispatcher.shutdown(3000);
    }

    @Test
    void customExecutorCanPropagateThreadContextAndReceivesShutdown() {
        final ThreadLocal<String> context = new ThreadLocal<String>();
        final java.util.concurrent.atomic.AtomicReference<String> seen =
                new java.util.concurrent.atomic.AtomicReference<String>();
        final AtomicInteger shutdownCalls = new AtomicInteger();
        final AuditExecutor executor = new AuditExecutor() {
            private volatile Thread thread;
            @Override public void execute(Runnable task) {
                thread = new Thread(new Runnable() {
                    @Override public void run() {
                        context.set("trace-1");
                        task.run();
                    }
                }, "custom-audit-executor");
                thread.setDaemon(true);
                thread.start();
            }
            @Override public void shutdown(long timeoutMillis) {
                shutdownCalls.incrementAndGet();
                Thread current = thread;
                if (current != null) {
                    current.interrupt();
                }
            }
        };
        final List<AuditEvent> stored = Collections.synchronizedList(new ArrayList<AuditEvent>());
        AuditStore store = new AuditStore() {
            @Override public void write(List<AuditEvent> events) {
                seen.set(context.get());
                stored.addAll(events);
            }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(10, 1, store, null,
                OverflowPolicy.BLOCK, 200L, null, executor);
        dispatcher.dispatch(new AuditEvent());
        dispatcher.shutdown(3000);
        assertEquals("trace-1", seen.get());
        assertEquals(1, stored.size());
        assertEquals(1, shutdownCalls.get());
    }

    @Test
    void concurrentBlockingOffersDoNotSerializeUnderLock() throws Exception {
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
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(1, 1, slowStore, handler,
                OverflowPolicy.BLOCK, 150L, null);

        dispatcher.dispatch(new AuditEvent());
        assertTrue(storeStarted.await(2, TimeUnit.SECONDS));
        dispatcher.dispatch(new AuditEvent());

        int threads = 8;
        final CountDownLatch ready = new CountDownLatch(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
            Thread thread = new Thread(new Runnable() {
                @Override public void run() {
                    ready.countDown();
                    try {
                        start.await(2, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    dispatcher.dispatch(new AuditEvent());
                    done.countDown();
                }
            });
            thread.setDaemon(true);
            thread.start();
        }
        assertTrue(ready.await(2, TimeUnit.SECONDS));
        long begin = System.currentTimeMillis();
        start.countDown();
        assertTrue(done.await(2, TimeUnit.SECONDS));
        long elapsed = System.currentTimeMillis() - begin;

        assertTrue(elapsed < 700L,
                "concurrent BLOCK offers must time out concurrently, elapsed=" + elapsed + "ms");
        assertEquals(threads, deadLettered.size());
        releaseStore.countDown();
        dispatcher.shutdown(3000);
    }

    @Test
    void dispatchAfterShutdownWritesDirectly() {
        final List<AuditEvent> stored = Collections.synchronizedList(new ArrayList<AuditEvent>());
        AuditStore store = new AuditStore() {
            @Override public void write(List<AuditEvent> events) { stored.addAll(events); }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(10, 10, store, null,
                OverflowPolicy.BLOCK);
        dispatcher.shutdown(2000);

        AuditEvent afterShutdown = new AuditEvent();
        afterShutdown.setEventId("after-shutdown");
        dispatcher.dispatch(afterShutdown);

        assertEquals(1, stored.size());
        assertEquals("after-shutdown", stored.get(0).getEventId());
    }
}
