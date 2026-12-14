package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.spi.AuditExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 默认单线程守护执行器，线程名与 1.x 保持一致：audit-dispatcher。 */
public class SingleThreadAuditExecutor implements AuditExecutor {
    private static final Logger log = LoggerFactory.getLogger(SingleThreadAuditExecutor.class);

    private final BlockingQueue<Runnable> tasks = new LinkedBlockingQueue<Runnable>();
    private final Thread worker;
    private volatile boolean running = true;

    public SingleThreadAuditExecutor() {
        this.worker = new Thread(new Runnable() {
            @Override public void run() { loop(); }
        }, "audit-dispatcher");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    @Override
    public void execute(Runnable task) {
        if (task != null && running) {
            tasks.offer(task);
        }
    }

    private void loop() {
        while (running || !tasks.isEmpty()) {
            Runnable task;
            try {
                task = tasks.poll(200, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (task == null) {
                continue;
            }
            try {
                task.run();
            } catch (Throwable t) {
                log.warn("audit executor task failed", t);
            }
        }
    }

    @Override
    public void shutdown(long timeoutMillis) {
        running = false;
        try {
            long wait = Math.max(1L, Math.min(timeoutMillis, 200L));
            worker.join(wait);
            if (worker.isAlive()) {
                worker.join(Math.max(0L, timeoutMillis));
            }
            if (worker.isAlive()) {
                worker.interrupt();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
