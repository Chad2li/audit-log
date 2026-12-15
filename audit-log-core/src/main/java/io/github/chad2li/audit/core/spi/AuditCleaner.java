package io.github.chad2li.audit.core.spi;

public interface AuditCleaner {
    CleanResult cleanExpired();

    CleanResult cleanBefore(long epochMillis, int batchSize);

    /**
     * 按批处理策略清理；默认实现退化为单策略批量大小，忽略批次数上限。
     * 支持截断语义的实现应覆盖该方法并在达到上限时返回 {@code truncated=true}。
     */
    default CleanResult cleanBefore(long epochMillis, CleanupPolicy policy) {
        return cleanBefore(epochMillis, policy == null ? 1 : policy.batchSize());
    }
}
