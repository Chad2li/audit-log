package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditExecutor;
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
import java.util.concurrent.CountDownLatch;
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
    private final AuditExecutor executor;
    private final CountDownLatch consumerDone = new CountDownLatch(1);
    private volatile boolean running = true;

    public AsyncAuditDispatcher(int capacity, int batchSize, AuditStore store,
                                AuditFailureHandler failureHandler, OverflowPolicy overflowPolicy) {
        this(capacity, batchSize, store, failureHandler, overflowPolicy,
                DEFAULT_OFFER_TIMEOUT_MILLIS, null, new SingleThreadAuditExecutor());
    }

    public AsyncAuditDispatcher(int capacity, int batchSize, AuditStore store,
                                AuditFailureHandler failureHandler, OverflowPolicy overflowPolicy,
                                long offerTimeoutMillis, AuditMetrics metrics) {
        this(capacity, batchSize, store, failureHandler, overflowPolicy,
                offerTimeoutMillis, metrics, new SingleThreadAuditExecutor());
    }

    public AsyncAuditDispatcher(int capacity, int batchSize, AuditStore store,
                                AuditFailureHandler failureHandler, OverflowPolicy overflowPolicy,
                                long offerTimeoutMillis, AuditMetrics metrics, AuditExecutor executor) {
        this.queue = new ArrayBlockingQueue<AuditEvent>(Math.max(1, capacity));
        this.batchSize = Math.max(1, batchSize);
        this.store = store;
        this.failureHandler = failureHandler;
        this.metrics = metrics;
        this.overflowPolicy = overflowPolicy == null ? OverflowPolicy.BLOCK : overflowPolicy;
        this.offerTimeoutMillis = Math.max(0L, offerTimeoutMillis);
        this.executor = executor == null ? new SingleThreadAuditExecutor() : executor;
        this.executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    // consume() 只提交一次：任何逃逸的 Throwable 都导致消费永久停止，因此失败后重启循环。
                    while (true) {
                        try {
                            consume();
                            return;
                        } catch (Throwable t) {
                            log.error("audit dispatch consumer failed, restarting", t);
                            if (!running && queue.isEmpty()) {
                                return;
                            }
                        }
                    }
                } finally {
                    consumerDone.countDown();
                }
            }
        });
    }

    @Override
    public void dispatch(AuditEvent event) {
        if (event == null) {
            return;
        }
        boolean direct = false;
        boolean rejected = false;
        boolean interrupted = false;
        boolean enqueued = false;
        boolean blockOffer = false;
        // 锁内只做状态检查和非阻塞入队；BLOCK 的定时 offer 放到锁外，避免生产者串行等待。
        synchronized (this) {
            if (!running) {
                direct = true;
            } else {
                switch (overflowPolicy) {
                    case DROP_OLDEST:
                        if (queue.offer(event)) {
                            enqueued = true;
                        } else {
                            queue.poll();
                            enqueued = queue.offer(event);
                        }
                        break;
                    case SYNC_FALLBACK:
                        enqueued = queue.offer(event);
                        break;
                    case BLOCK:
                    default:
                        blockOffer = true;
                        break;
                }
            }
        }
        if (blockOffer) {
            try {
                enqueued = queue.offer(event, offerTimeoutMillis, TimeUnit.MILLISECONDS);
                if (!enqueued) {
                    rejected = true;
                } else {
                    synchronized (this) {
                        if (!running && queue.remove(event)) {
                            // shutdown 已发生且队列无人消费：撤下事件改为同步写入。
                            enqueued = false;
                            direct = true;
                        }
                    }
                }
            } catch (InterruptedException e) {
                interrupted = true;
                direct = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (rejected) {
            reject(event, new IllegalStateException(
                    "audit queue is full, offer timed out after " + offerTimeoutMillis + "ms"));
            return;
        }
        if (direct) {
            writeDirect(event);
            return;
        }
        if (enqueued) {
            gaugeQueueDepth();
        } else {
            // DROP_OLDEST / SYNC_FALLBACK 的兜底同步写入
            writeDirect(event);
        }
    }

    private void reject(AuditEvent event, RuntimeException error) {
        increment("audit.queue.rejected", "policy", overflowPolicy.name());
        handleFailure(event, error);
    }

    private void handleFailure(AuditEvent event, Throwable error) {
        if (failureHandler == null) {
            log.error("audit dispatch failed, event={}", event.getEventId(), error);
            return;
        }
        try {
            failureHandler.handle(event, error);
        } catch (Throwable e) {
            log.error("audit failure handler failed, event={}", event.getEventId(), e);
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
            safeWriteBatch(batch);
        }
        batch.clear();
        queue.drainTo(batch);
        batch.remove(POISON);
        safeWriteBatch(batch);
    }

    /** 任何一次批写异常都不能杀死消费线程，否则后续投递永久停止。 */
    private void safeWriteBatch(List<AuditEvent> batch) {
        if (batch.isEmpty()) {
            return;
        }
        try {
            writeBatch(batch);
        } catch (Throwable e) {
            log.error("audit dispatch loop failed, batchSize={}", batch.size(), e);
            for (AuditEvent event : batch) {
                handleFailure(event, e);
            }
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
            handleFailure(event, last);
        }
    }

    private void writeDirect(AuditEvent event) {
        if (store == null) {
            return;
        }
        try {
            store.write(java.util.Collections.singletonList(event));
        } catch (RuntimeException e) {
            handleFailure(event, e);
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
        try {
            if (metrics != null) {
                metrics.gauge("audit.queue.depth", queue.size(), tags("policy", overflowPolicy.name()));
            }
        } catch (RuntimeException e) {
            log.warn("audit metrics gauge failed", e);
        }
    }

    private void increment(String name, String key, String value) {
        try {
            if (metrics != null) {
                metrics.increment(name, tags(key, value));
            }
        } catch (RuntimeException e) {
            log.warn("audit metrics increment failed, name={}", name, e);
        }
    }

    private void record(String name, long millis, String key, String value) {
        try {
            if (metrics != null) {
                metrics.record(name, millis, tags(key, value));
            }
        } catch (RuntimeException e) {
            log.warn("audit metrics record failed, name={}", name, e);
        }
    }

    private Map<String, String> tags(String key, String value) {
        Map<String, String> tags = new LinkedHashMap<String, String>();
        tags.put(key, value);
        return Collections.unmodifiableMap(tags);
    }

    @Override
    public void shutdown(long timeoutMillis) {
        synchronized (this) {
            running = false;
        }
        try {
            queue.offer(POISON, timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            consumerDone.await(Math.max(0L, timeoutMillis), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            executor.shutdown(Math.max(0L, timeoutMillis));
        } catch (RuntimeException e) {
            log.warn("audit executor shutdown failed", e);
        }
        // 工作线程可能已退出而队列里仍有事件；这里兜底排空，并过滤哨兵。
        List<AuditEvent> leftover = new ArrayList<AuditEvent>();
        queue.drainTo(leftover);
        leftover.remove(POISON);
        safeWriteBatch(leftover);
    }
}
