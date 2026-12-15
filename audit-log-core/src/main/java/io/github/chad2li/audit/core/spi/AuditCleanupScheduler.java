package io.github.chad2li.audit.core.spi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@link AuditCleaner} 的周期调度与单飞保护。
 *
 * <p>按固定延迟执行 {@link AuditCleaner#cleanExpired()}；同一实例不会并发执行两次清理。
 * 单次清理异常会被记录并吞掉，避免 {@code ScheduledExecutorService} 停止后续调度。</p>
 */
public class AuditCleanupScheduler implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(AuditCleanupScheduler.class);

    private final AuditCleaner cleaner;
    private final long intervalMillis;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile ScheduledExecutorService executor;

    public AuditCleanupScheduler(AuditCleaner cleaner, long intervalMillis) {
        if (intervalMillis <= 0) {
            throw new IllegalArgumentException("intervalMillis must be positive");
        }
        this.cleaner = cleaner;
        this.intervalMillis = intervalMillis;
    }

    /** 启动周期调度；重复调用无效果。 */
    public void start() {
        if (cleaner == null) {
            return;
        }
        if (!started.compareAndSet(false, true)) {
            return;
        }
        ScheduledExecutorService pool = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "audit-log-cleaner");
                thread.setDaemon(true);
                return thread;
            }
        });
        this.executor = pool;
        pool.scheduleWithFixedDelay(new Runnable() {
            @Override public void run() {
                runOnce();
            }
        }, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
    }

    /** 执行一次清理；正在执行时直接返回 {@code null}。 */
    public CleanResult runOnce() {
        if (cleaner == null || !running.compareAndSet(false, true)) {
            return null;
        }
        try {
            CleanResult result = cleaner.cleanExpired();
            if (result != null && result.isTruncated()) {
                log.info("audit cleanup truncated: deleted={} batches={}",
                        result.getDeleted(), result.getBatches());
            }
            return result;
        } catch (RuntimeException e) {
            log.error("audit cleanup failed", e);
            return null;
        } finally {
            running.set(false);
        }
    }

    @Override
    public void close() {
        started.set(false);
        ScheduledExecutorService pool = executor;
        this.executor = null;
        if (pool != null) {
            pool.shutdownNow();
        }
    }
}
