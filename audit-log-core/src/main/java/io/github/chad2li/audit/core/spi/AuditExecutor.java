package io.github.chad2li.audit.core.spi;

/**
 * 异步投递执行器 SPI。业务可覆盖该 Bean，在 {@link #execute(Runnable)} 中
 * 包装任务以复制线程上下文（如 traceId/MDC）；{@link #shutdown(long)} 用于
 * 停止消费任务，共享线程池可自行决定不强制关闭。
 */
public interface AuditExecutor {
    void execute(Runnable task);

    void shutdown(long timeoutMillis);
}
