package io.github.chad2li.audit.storage.es;

/** delete-by-query 的结构化结果：实际删除数与版本冲突数。 */
public final class EsDeleteResult {
    private final long deleted;
    private final long versionConflicts;

    public EsDeleteResult(long deleted, long versionConflicts) {
        this.deleted = Math.max(0L, deleted);
        this.versionConflicts = Math.max(0L, versionConflicts);
    }

    public static EsDeleteResult deletedOnly(long deleted) {
        return new EsDeleteResult(deleted, 0L);
    }

    public long getDeleted() {
        return deleted;
    }

    public long getVersionConflicts() {
        return versionConflicts;
    }
}
