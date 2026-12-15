package io.github.chad2li.audit.storage.es;

/**
 * 审计索引生命周期辅助：首次写入前按需创建索引，线程安全且失败后可重试。
 */
public final class EsIndexLifecycle {
    private final EsAuditClient client;
    private final String index;
    private final String createIndexBody;
    private final boolean autoCreate;
    private volatile boolean ready;

    public EsIndexLifecycle(EsAuditClient client, String index, String createIndexBody, boolean autoCreate) {
        this.client = client;
        this.index = index;
        this.createIndexBody = createIndexBody;
        this.autoCreate = autoCreate;
    }

    /**
     * 确保索引存在；{@code autoCreate=false} 时直接返回。
     * 创建失败不会标记 ready，下次调用会重试。
     */
    public void ensureIndex() {
        if (!autoCreate || ready) {
            return;
        }
        synchronized (this) {
            if (ready) {
                return;
            }
            if (!client.indexExists(index)) {
                client.createIndex(index, createIndexBody);
            }
            ready = true;
        }
    }

    /** 重置就绪状态，用于索引被外部删除后的恢复或测试。 */
    public void invalidate() {
        ready = false;
    }

    public boolean isReady() {
        return ready;
    }
}
