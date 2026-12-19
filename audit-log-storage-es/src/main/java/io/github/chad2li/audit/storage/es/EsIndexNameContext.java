package io.github.chad2li.audit.storage.es;

/** 索引名解析上下文：配置的索引模板、租户标识与事件时间。 */
public final class EsIndexNameContext {
    private final String configuredIndex;
    private final String tenantId;
    private final long createdAtEpochMillis;

    public EsIndexNameContext(String configuredIndex, String tenantId, long createdAtEpochMillis) {
        this.configuredIndex = configuredIndex;
        this.tenantId = tenantId == null ? "" : tenantId;
        this.createdAtEpochMillis = createdAtEpochMillis;
    }

    public String getConfiguredIndex() {
        return configuredIndex;
    }

    public String getTenantId() {
        return tenantId;
    }

    public long getCreatedAtEpochMillis() {
        return createdAtEpochMillis;
    }
}
