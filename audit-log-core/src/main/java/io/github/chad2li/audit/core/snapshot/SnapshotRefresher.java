package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditMetrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

/**
 * 快照刷新编排：单飞刷新、内容版本比较、前后钩子与指标。
 *
 * <p>并发调用共享同一次刷新；仅有内容 hash 变化时版本递增并触发后置钩子。</p>
 */
public class SnapshotRefresher {
    private final SnapshotManager snapshots;
    private final List<AuditConfigSource> sources;
    private final AuditMetrics metrics;
    private final CopyOnWriteArrayList<Hook> hooks = new CopyOnWriteArrayList<Hook>();
    private final Object flightLock = new Object();
    private final Object versionLock = new Object();
    private FutureTask<SnapshotManager.RefreshResult> inFlight;
    private volatile long refreshVersion;

    public SnapshotRefresher(SnapshotManager snapshots, List<AuditConfigSource> sources,
                             AuditMetrics metrics) {
        this.snapshots = snapshots;
        this.sources = new ArrayList<AuditConfigSource>(
                sources == null ? Collections.<AuditConfigSource>emptyList() : sources);
        this.metrics = metrics;
    }

    public void addHook(Hook hook) {
        if (hook != null) {
            hooks.add(hook);
        }
    }

    public void removeHook(Hook hook) {
        hooks.remove(hook);
    }

    /** 最近一次产生内容变更的刷新版本号。 */
    public long refreshVersion() {
        return refreshVersion;
    }

    public SnapshotManager.RefreshResult refresh() {
        final FutureTask<SnapshotManager.RefreshResult> task;
        final boolean owner;
        synchronized (flightLock) {
            if (inFlight != null) {
                task = inFlight;
                owner = false;
            } else {
                task = new FutureTask<SnapshotManager.RefreshResult>(() -> doRefresh());
                inFlight = task;
                owner = true;
            }
        }
        if (owner) {
            try {
                task.run();
            } finally {
                synchronized (flightLock) {
                    if (inFlight == task) {
                        inFlight = null;
                    }
                }
            }
        }
        try {
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuditConfigException("snapshot refresh interrupted", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new AuditConfigException("snapshot refresh failed", cause);
        }
    }

    private SnapshotManager.RefreshResult doRefresh() {
        for (Hook hook : hooks) {
            try {
                hook.beforeRefresh();
            } catch (RuntimeException ignored) {
                // 钩子失败不影响刷新
            }
        }
        for (AuditConfigSource source : sources) {
            if (source.refreshable()) {
                try {
                    source.refresh();
                } catch (RuntimeException e) {
                    throw new AuditConfigException("refresh config source failed: " + source.name(), e);
                }
            }
        }
        long beforeVersion = refreshVersion;
        SnapshotManager.RefreshResult result = snapshots.refreshWithResult();
        if (result.isChanged()) {
            synchronized (versionLock) {
                refreshVersion = beforeVersion + 1;
            }
        }
        increment("audit.snapshot.refresh");
        if (result.isChanged()) {
            increment("audit.snapshot.changed");
        }
        for (Hook hook : hooks) {
            try {
                hook.afterRefresh(result);
            } catch (RuntimeException ignored) {
                // 钩子失败不影响刷新
            }
        }
        return result;
    }

    private void increment(String name) {
        if (metrics == null) {
            return;
        }
        try {
            metrics.increment(name);
        } catch (RuntimeException ignored) {
            // metrics must not break refresh
        }
    }

    /** 刷新前后钩子；钩子异常被隔离。 */
    public interface Hook {
        default void beforeRefresh() { }
        default void afterRefresh(SnapshotManager.RefreshResult result) { }
    }
}
