package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.CleanResult;

/** 按 createdAt 清理 Elasticsearch 中的过期审计数据。 */
public class EsAuditCleaner implements AuditCleaner {
    private static final long DAY_MILLIS = 86400000L;

    private final EsAuditClient client;
    private final EsAuditProperties properties;
    private final int retentionDays;
    private final String index;

    public EsAuditCleaner(EsAuditClient client, EsAuditProperties properties, int retentionDays) {
        this.client = client;
        this.properties = properties;
        this.retentionDays = retentionDays;
        this.index = properties.requireValidIndex();
    }

    @Override
    public CleanResult cleanExpired() {
        long cutoff = System.currentTimeMillis() - retentionDays * DAY_MILLIS;
        return cleanBefore(cutoff, properties.getCleanupBatchSize());
    }

    @Override
    public CleanResult cleanBefore(long epochMillis, int batchSize) {
        if (epochMillis > System.currentTimeMillis()) {
            throw new IllegalArgumentException("cutoff must not be in the future");
        }
        int size = batchSize > 0 ? batchSize : properties.getCleanupBatchSize();
        size = Math.max(1, size);
        if (!client.indexExists(index)) {
            return new CleanResult(0, 0, false);
        }
        long deleted = 0L;
        int batches = 0;
        while (true) {
            long deletedThisRound = client.deleteByCreatedAtBefore(index, epochMillis, size);
            batches++;
            deleted += deletedThisRound;
            if (deletedThisRound < size) {
                break;
            }
        }
        return new CleanResult((int) Math.min(deleted, Integer.MAX_VALUE), batches, false);
    }
}
