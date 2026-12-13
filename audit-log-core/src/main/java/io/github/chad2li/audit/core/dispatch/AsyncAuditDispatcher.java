package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditFailureHandler;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.AuditStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

public class AsyncAuditDispatcher implements AuditDispatcher {
    private static final Logger log = LoggerFactory.getLogger(AsyncAuditDispatcher.class);
    private static final AuditEvent POISON = new AuditEvent();
    private static final long DEFAULT_OFFER_TIMEOUT_MILLIS = 200L;

    private final BlockingQueue<AuditEvent> queue;
    private final AuditStore store;
    private final AuditFailureHandler failureHandler;
    private final AuditMetrics metrics;
    private final int batchSize;
    private final OverflowPolicy overflowPolicy;
    private final long offerTimeoutMillis;
    private final Thread worker;
    private volatile boolean running = true;

    public AsyncAuditDispatcher(int capacity, int batchSize, AuditStore store,
                                AuditFailureHandler failureHandler, OverflowPolicy overflowPolicy) {
        this(capacity, batchSize, store, failureHandler, overflowPolicy,
                DEFAULT_OFFER_TIMEOUT_MILLIS, null);
    }

    public AsyncAuditDispatcher(int capacity, int batchSize, AuditStore store,
                                AuditFailureHandler failureHandler, OverflowPolicy overflowPolicy,
                                long offerTimeoutMillis, AuditMetrics metrics) {
        this.queue = new ArrayBlockingQueue<AuditEvent>(Math.max(1, capacity));
        this.batchSize = Math.max(1, batchSize);
        this.store = store;
        this.failureHandler = failureHandler;
        this.metrics = metrics;
        this.overflowPolicy = overflowPolicy == null ? OverflowPolicy.BLOCK : overflowPolicy;
        this.offerTimeoutMillis = Math.max(0L, offerTimeoutMillis);
        this.worker = new Thread(new Runnable() {
            @Override public void run() { consume(); }
        }, "audit-dispatcher");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    @Override
    public void dispatch(AuditEvent event) {
        if (event == null) {
            return;
        }
        if (!running) {
            writeDirect(event);
            return;
        }
        try {
            switch (overflowPolicy) {
                case DROP_OLDEST:
                    if (!queue.offer(event)) {
                        queue.poll();
                        if (!queue.offer(event)) {
                            writeDirect(event);
                        }
                    }
                    break;
                case SYNC_FALLBACK:
                    if (!queue.offer(event)) {
                        writeDirect(event);
                    }
                    break;
                case BLOCK:
                default:
                    if (!queue.offer(event, offerTimeoutMillis, TimeUnit.MILLISECONDS)) {
                        reject(event, new IllegalStateException(
                                "audit queue is full, offer timed out after "
                                        + offerTimeoutMillis + "ms"));
                    }
                    break;
            }
            gaugeQueueDepth();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            writeDirect(event);
        }
    }

    private void reject(AuditEvent event, RuntimeException error) {
        increment("audit.queue.rejected", "policy", overflowPolicy.name());
        if (failureHandler != null) {
            try {
                failureHandler.handle(event, error);
            } catch (RuntimeException e) {
                log.error("audit failure handler failed for rejected event={}", event.getEventId(), e);
            }
        } else {
            log.error("audit queue rejected event={} after {}ms", event.getEventId(), offerTimeoutMillis, error);
        }
    }

    private void consume() {
        List<AuditEvent> batch = new ArrayList<AuditEvent>(batchSize);
        while (running || !queue.isEmpty()) {
            AuditEvent first;
            try {
                first = queue.poll(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (first == null) {
                continue;
            }
            if (first == POISON) {
                break;
            }
            batch.clear();
            batch.add(first);
            queue.drainTo(batch, batchSize - 1);
            batch.remove(POISON);
            writeBatch(batch);
        }
        batch.clear();
        queue.drainTo(batch);
        if (!batch.isEmpty()) {
            writeBatch(batch);
        }
    }

    private void writeBatch(List<AuditEvent> batch) {
        if (store == null || batch.isEmpty()) {
            return;
        }
        RuntimeException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            long start = System.currentTimeMillis();
            try {
                store.write(batch);
                record("audit.store.write.millis", System.currentTimeMillis() - start,
                        "storage", store.getClass().getSimpleName());
                return;
            } catch (RuntimeException e) {
                record("audit.store.write.millis", System.currentTimeMillis() - start,
                        "storage", store.getClass().getSimpleName());
                last = e;
                sleep(50L * (attempt + 1));
            }
        }
        for (AuditEvent event : batch) {
            if (failureHandler != null) {
                failureHandler.handle(event, last);
            } else {
                log.error("audit dispatch failed, event={}", event.getEventId(), last);
            }
        }
    }

    private void writeDirect(AuditEvent event) {
        if (store == null) {
            return;
        }
        try {
            store.write(java.util.Collections.singletonList(event));
        } catch (RuntimeException e) {
            if (failureHandler != null) {
                failureHandler.handle(event, e);
            } else {
                log.error("audit dispatch failed, event={}", event.getEventId(), e);
            }
        }
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void gaugeQueueDepth() {
        if (metrics != null) {
            metrics.gauge("audit.queue.depth", queue.size(), tags("policy", overflowPolicy.name()));
        }
    }

    private void increment(String name, String key, String value) {
        if (metrics != null) {
            metrics.increment(name, tags(key, value));
        }
    }

    private void record(String name, long millis, String key, String value) {
        if (metrics != null) {
            metrics.record(name, millis, tags(key, value));
        }
    }

    private Map<String, String> tags(String key, String value) {
        Map<String, String> tags = new LinkedHashMap<String, String>();
        tags.put(key, value);
        return Collections.unmodifiableMap(tags);
    }

    @Override
    public void shutdown(long timeoutMillis) {
        running = false;
        try {
            if (!queue.offer(POISON, timeoutMillis, TimeUnit.MILLISECONDS)) {
                worker.interrupt();
            }
            worker.join(timeoutMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
