package io.github.chad2li.audit.core.spi;

public class CleanResult {
    private final int deleted;
    private final int batches;
    private final boolean truncated;

    public CleanResult(int deleted, int batches, boolean truncated) {
        this.deleted = deleted;
        this.batches = batches;
        this.truncated = truncated;
    }
    public int getDeleted() { return deleted; }
    public int getBatches() { return batches; }
    public boolean isTruncated() { return truncated; }
}
