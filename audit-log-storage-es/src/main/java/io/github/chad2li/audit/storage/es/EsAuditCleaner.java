package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.core.spi.CleanupPolicy;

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
        return cleanBefore(cutoff, CleanupPolicy.ofBatchSize(properties.getCleanupBatchSize()));
    }

    @Override
    public CleanResult cleanBefore(long epochMillis, int batchSize) {
        int size = batchSize > 0 ? batchSize : properties.getCleanupBatchSize();
        return cleanBefore(epochMillis, CleanupPolicy.ofBatchSize(size));
    }

    @Override
    public CleanResult cleanBefore(long epochMillis, CleanupPolicy policy) {
        if (epochMillis > System.currentTimeMillis()) {
            throw new IllegalArgumentException("cutoff must not be in the future");
        }
        CleanupPolicy effective = policy == null
                ? CleanupPolicy.ofBatchSize(properties.getCleanupBatchSize()) : policy;
        int size = effective.batchSize();
        if (!client.indexExists(index)) {
            return new CleanResult(0, 0, false);
        }
        long deleted = 0L;
        int batches = 0;
        boolean truncated = false;
        while (true) {
            EsDeleteResult result = client.deleteByCreatedAtBeforeDetailed(index, epochMillis, size);
            long deletedThisRound = result.getDeleted();
            if (deletedThisRound <= 0) {
                break;
            }
            batches++;
            deleted += deletedThisRound;
            if (result.getVersionConflicts() > 0) {
                // 并发更新导致部分文档未删，下个清理周期重试
                truncated = true;
                break;
            }
            if (deletedThisRound < size) {
                break;
            }
            if (effective.hasBatchLimit() && batches >= effective.maxBatches()) {
                truncated = true;
                break;
            }
        }
        return new CleanResult((int) Math.min(deleted, Integer.MAX_VALUE), batches, truncated);
    }
}
