package io.github.chad2li.audit.core.spi;

public interface AuditCleaner {
    CleanResult cleanExpired();
    CleanResult cleanBefore(long epochMillis, int batchSize);
}
