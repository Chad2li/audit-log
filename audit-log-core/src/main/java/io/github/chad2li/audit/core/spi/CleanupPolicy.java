package io.github.chad2li.audit.core.spi;

/**
 * 清理批处理策略：每批删除条数与单次清理的最大批次数。
 *
 * <p>当达到 {@link #maxBatches()} 上限且最后一批仍为满批时，清理结果会标记
 * {@link CleanResult#isTruncated()}，由调度器在下一周期继续处理。</p>
 */
public final class CleanupPolicy {
    /** 不限制单次清理批次数。 */
    public static final int UNLIMITED_BATCHES = -1;

    private final int batchSize;
    private final int maxBatches;

    public CleanupPolicy(int batchSize, int maxBatches) {
        this.batchSize = Math.max(1, batchSize);
        this.maxBatches = maxBatches <= 0 ? UNLIMITED_BATCHES : maxBatches;
    }

    public static CleanupPolicy ofBatchSize(int batchSize) {
        return new CleanupPolicy(batchSize, UNLIMITED_BATCHES);
    }

    public int batchSize() {
        return batchSize;
    }

    public int maxBatches() {
        return maxBatches;
    }

    public boolean hasBatchLimit() {
        return maxBatches != UNLIMITED_BATCHES;
    }
}
