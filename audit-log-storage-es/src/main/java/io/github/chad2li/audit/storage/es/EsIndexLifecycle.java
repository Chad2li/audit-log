package io.github.chad2li.audit.storage.es;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 审计索引生命周期：按需创建索引，动态模式下托管 ILM、索引模板与别名。
 * 线程安全，失败后可重试。
 */
public final class EsIndexLifecycle {
    private static final int MAX_CACHED_INDICES = 4096;

    private final EsAuditClient client;
    private final EsAuditProperties properties;
    private final EsIndexNameStrategy strategy;
    private final long retentionDays;
    private final String createIndexBody;
    private final String mappingsJson;
    private final boolean autoCreate;
    private final boolean dynamic;
    private final boolean ilmEnabled;
    private final String ilmPolicyName;
    private final long cacheTtlMillis;

    private final Map<String, Long> readyAt = new ConcurrentHashMap<String, Long>();
    private volatile boolean bootstrapReady;
    private volatile boolean ready;

    // 兼容旧构造：单索引固定行为
    private final String legacyIndex;

    LongSupplier clock = System::currentTimeMillis;

    public EsIndexLifecycle(EsAuditClient client, EsAuditProperties properties,
                            EsIndexNameStrategy strategy, long retentionDays,
                            String createIndexBody, String mappingsJson) {
        if (client == null) {
            throw new IllegalArgumentException("EsAuditClient must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("EsAuditProperties must not be null");
        }
        if (strategy == null) {
            throw new IllegalArgumentException("EsIndexNameStrategy must not be null");
        }
        this.client = client;
        this.properties = properties;
        this.strategy = strategy;
        this.retentionDays = retentionDays;
        this.createIndexBody = createIndexBody;
        this.mappingsJson = mappingsJson;
        this.autoCreate = properties.isAutoCreateIndex();
        this.dynamic = strategy.dynamic();
        this.legacyIndex = null;
        this.ilmEnabled = dynamic && autoCreate && properties.getIlm().isEnabled();
        this.ilmPolicyName = resolveIlmPolicyName();
        long ttlSeconds = properties.getIndexCacheTtlSeconds();
        this.cacheTtlMillis = ttlSeconds > 0 ? ttlSeconds * 1000L : 0L;
        if (dynamic && autoCreate) {
            validateDynamicStrategy();
        }
    }

    /** 旧版单索引构造，保留以兼容既有调用方与测试。 */
    public EsIndexLifecycle(EsAuditClient client, String index, String createIndexBody, boolean autoCreate) {
        if (client == null) {
            throw new IllegalArgumentException("EsAuditClient must not be null");
        }
        this.client = client;
        this.properties = null;
        this.strategy = null;
        this.retentionDays = 0L;
        this.createIndexBody = createIndexBody;
        this.mappingsJson = null;
        this.autoCreate = autoCreate;
        this.dynamic = false;
        this.ilmEnabled = false;
        this.ilmPolicyName = null;
        this.cacheTtlMillis = 0L;
        this.legacyIndex = index;
    }

    private String resolveIlmPolicyName() {
        if (!ilmEnabled) {
            return null;
        }
        String configured = properties.getIlm().getPolicyName();
        String policy = configured != null && !configured.isEmpty()
                ? configured : strategy.baseName() + "-policy";
        if (!EsIndexNames.isValidIndexName(policy)) {
            throw new IllegalArgumentException("invalid ilm policy name: " + policy);
        }
        return policy;
    }

    private void validateDynamicStrategy() {
        if (strategy.baseName() == null || !EsIndexNames.isValidIndexName(strategy.baseName())) {
            throw new IllegalArgumentException("dynamic EsIndexNameStrategy must provide a valid baseName");
        }
        String pattern = strategy.indexPattern();
        if (pattern == null || pattern.isEmpty() || !pattern.endsWith("*")
                || !EsIndexNames.isValidPattern(pattern)) {
            throw new IllegalArgumentException("dynamic EsIndexNameStrategy must provide an indexPattern ending with *");
        }
    }

    /**
     * 旧版入口：确保固定索引存在。
     */
    public void ensureIndex() {
        if (legacyIndex == null) {
            throw new IllegalStateException("legacy ensureIndex() used without legacy index");
        }
        if (!autoCreate || ready) {
            return;
        }
        synchronized (this) {
            if (ready) {
                return;
            }
            if (!client.indexExists(legacyIndex)) {
                client.createIndex(legacyIndex, createIndexBody);
            }
            ready = true;
        }
    }

    /**
     * 确保具体索引就绪。动态且自动创建时先完成模板/ILM 引导并挂别名。
     */
    public void ensureIndex(String index, String alias) {
        if (!autoCreate) {
            return;
        }
        if (!dynamic) {
            ensureStatic(index);
            return;
        }
        ensureBootstrap();
        ensureDynamicIndex(index, alias);
    }

    private void ensureStatic(String index) {
        if (isReady(index)) {
            return;
        }
        synchronized (this) {
            if (isReady(index)) {
                return;
            }
            if (!client.indexExists(index)) {
                client.createIndex(index, createIndexBody);
            }
            markReady(index);
        }
    }

    private void ensureDynamicIndex(String index, String alias) {
        if (isReady(index)) {
            return;
        }
        synchronized (this) {
            if (isReady(index)) {
                return;
            }
            boolean exists = client.indexExists(index);
            if (!exists) {
                client.createIndex(index, ilmEnabled ? dynamicCreateBody() : createIndexBody);
            } else if (ilmEnabled) {
                client.putIndexSettings(index, "{\"index.lifecycle.name\":\"" + ilmPolicyName + "\"}");
            }
            client.putAlias(index, alias);
            markReady(index);
        }
    }

    private boolean isReady(String index) {
        if (cacheTtlMillis <= 0) {
            return false;
        }
        Long timestamp = readyAt.get(index);
        if (timestamp == null) {
            return false;
        }
        if (clock.getAsLong() - timestamp >= cacheTtlMillis) {
            readyAt.remove(index);
            return false;
        }
        return true;
    }

    private void markReady(String index) {
        if (cacheTtlMillis <= 0) {
            return;
        }
        if (readyAt.size() >= MAX_CACHED_INDICES) {
            readyAt.clear();
        }
        readyAt.put(index, clock.getAsLong());
    }

    private void ensureBootstrap() {
        if (bootstrapReady) {
            return;
        }
        synchronized (this) {
            if (bootstrapReady) {
                return;
            }
            ensureIlm();
            client.putIndexTemplate(strategy.baseName() + "-template", templateBody());
            bootstrapReady = true;
        }
    }

    private void ensureIlm() {
        if (!ilmEnabled) {
            return;
        }
        String customBody = properties.getIlm().getPolicyBody();
        if (customBody != null && !customBody.trim().isEmpty()) {
            client.putIlmPolicy(ilmPolicyName, customBody);
            return;
        }
        if (!client.ilmPolicyExists(ilmPolicyName)) {
            client.putIlmPolicy(ilmPolicyName, defaultPolicyBody());
        }
    }

    private String defaultPolicyBody() {
        return "{\"policy\":{\"phases\":{\"hot\":{\"min_age\":\"0ms\",\"actions\":{}},"
                + "\"delete\":{\"min_age\":\"" + retentionDays + "d\",\"actions\":{\"delete\":{}}}}}}";
    }

    private String templateBody() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"index_patterns\":[\"").append(strategy.indexPattern()).append("\"],")
                .append("\"priority\":200,\"template\":{");
        if (ilmEnabled) {
            sb.append("\"settings\":{\"index.lifecycle.name\":\"").append(ilmPolicyName).append("\"},");
        }
        sb.append("\"mappings\":").append(mappingsJson).append("}}");
        return sb.toString();
    }

    private String dynamicCreateBody() {
        return "{\"settings\":{\"index.lifecycle.name\":\"" + ilmPolicyName + "\"},\"mappings\":"
                + mappingsJson + "}";
    }

    /** 重置就绪状态，用于索引被外部删除后的恢复或测试。 */
    public void invalidate() {
        bootstrapReady = false;
        ready = false;
        readyAt.clear();
    }

    /** 批量写失败后驱逐单个索引的就绪状态，确保重试时重新校验。 */
    public void evict(String index) {
        if (index != null) {
            readyAt.remove(index);
        }
    }

    public boolean isReady() {
        if (legacyIndex != null) {
            return ready;
        }
        return bootstrapReady;
    }
}
