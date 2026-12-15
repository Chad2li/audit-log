package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.spi.AuditConfigSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

public class SnapshotManager {
    private static final int DEFAULT_TENANT_VIEW_LIMIT = 1024;

    private final List<AuditConfigSource> sources;
    private final int tenantViewLimit;
    private final AtomicReference<CompiledSnapshot> current =
            new AtomicReference<CompiledSnapshot>(CompiledSnapshot.empty());
    private final Object refreshLock = new Object();
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();

    public SnapshotManager(List<AuditConfigSource> sources) {
        this(sources, DEFAULT_TENANT_VIEW_LIMIT);
    }

    public SnapshotManager(List<AuditConfigSource> sources, int tenantViewLimit) {
        this.sources = new ArrayList<AuditConfigSource>(
                sources == null ? Collections.<AuditConfigSource>emptyList() : sources);
        this.tenantViewLimit = Math.max(0, tenantViewLimit);
        refresh();
    }

    public CompiledSnapshot current() {
        return current.get();
    }

    /** 注册快照切换监听器（在快照引用切换后同步回调）。 */
    public void addListener(Runnable listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    public void refresh() {
        refreshWithResult();
    }

    /** 刷新并返回是否产生了新快照；单飞执行，并发调用共享一次刷新结果。 */
    public RefreshResult refreshWithResult() {
        synchronized (refreshLock) {
            SnapshotCompiler.MergedSnapshot merged = SnapshotCompiler.merge(sources);
            SnapshotCompiler.validate(merged.snapshot());
            String contentHash = ContentHash.sha256(merged.canonicalContent());
            CompiledSnapshot existing = current.get();
            if (existing != null && contentHash.equals(existing.contentHash())) {
                // 内容未变：复用旧快照，候选缓存与租户视图不失效。
                return new RefreshResult(false, existing.revision(), contentHash);
            }
            CompiledSnapshot next = new CompiledSnapshot(merged.snapshot(), contentHash, tenantViewLimit);
            current.set(next);
            for (Runnable listener : listeners) {
                try {
                    listener.run();
                } catch (RuntimeException ignored) {
                    // 监听器失败不影响快照切换
                }
            }
            return new RefreshResult(true, next.revision(), contentHash);
        }
    }

    /** 刷新结果快照。 */
    public static final class RefreshResult {
        private final boolean changed;
        private final long revision;
        private final String contentHash;

        public RefreshResult(boolean changed, long revision, String contentHash) {
            this.changed = changed;
            this.revision = revision;
            this.contentHash = contentHash;
        }

        public boolean isChanged() { return changed; }
        public long getRevision() { return revision; }
        public String getContentHash() { return contentHash; }
    }
}
