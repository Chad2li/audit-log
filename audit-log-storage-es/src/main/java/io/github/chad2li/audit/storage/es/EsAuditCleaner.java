package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.core.spi.CleanupPolicy;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 按 createdAt 清理 Elasticsearch 中的过期审计数据，支持多索引与 ILM 托管。 */
public class EsAuditCleaner implements AuditCleaner {
    private static final long DAY_MILLIS = 86400000L;

    private final EsAuditClient client;
    private final EsAuditProperties properties;
    private final int retentionDays;
    private final EsIndexNameStrategy strategy;
    private final boolean ilmManaged;

    public EsAuditCleaner(EsAuditClient client, EsAuditProperties properties, int retentionDays) {
        this(client, properties, retentionDays, new TemplateEsIndexNameStrategy(properties));
    }

    public EsAuditCleaner(EsAuditClient client, EsAuditProperties properties, int retentionDays,
                          EsIndexNameStrategy strategy) {
        this.client = client;
        this.properties = properties;
        this.retentionDays = retentionDays;
        this.strategy = strategy == null ? new TemplateEsIndexNameStrategy(properties) : strategy;
        this.ilmManaged = this.strategy.dynamic()
                && properties.isAutoCreateIndex()
                && properties.getIlm().isEnabled();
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
        if (ilmManaged) {
            return new CleanResult(0, 0, false);
        }
        CleanupPolicy effective = policy == null
                ? CleanupPolicy.ofBatchSize(properties.getCleanupBatchSize()) : policy;
        int size = effective.batchSize();
        List<String> indices = resolveIndices();
        long deleted = 0L;
        int batches = 0;
        boolean truncated = false;
        for (String index : indices) {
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
            if (truncated) {
                break;
            }
        }
        return new CleanResult((int) Math.min(deleted, Integer.MAX_VALUE), batches, truncated);
    }

    private List<String> resolveIndices() {
        Set<String> names = new LinkedHashSet<String>();
        if (strategy.dynamic()) {
            addAll(names, client.listIndices(strategy.indexPattern()));
            return new ArrayList<String>(names);
        }
        String base = strategy.baseName();
        if (base == null || base.isEmpty()) {
            base = properties.getIndex();
        }
        addAll(names, client.listIndices(base));
        try {
            addAll(names, client.listIndices(base + "-*"));
        } catch (UnsupportedOperationException ignored) {
            // 旧自定义客户端不支持通配枚举：静态无租户场景仍清理精确索引
        }
        return new ArrayList<String>(names);
    }

    private static void addAll(Set<String> target, List<String> names) {
        if (names == null) {
            return;
        }
        for (String name : names) {
            if (name != null && !name.isEmpty()) {
                target.add(name);
            }
        }
    }
}
