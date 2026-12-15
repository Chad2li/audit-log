package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.dispatch.OverflowPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "audit")
public class AuditProperties {
    private boolean enabled = true;
    private String basePackages;
    private DeliveryPolicy deliveryPolicy = DeliveryPolicy.ALWAYS;
    private boolean async = true;
    private int queueCapacity = 10000;
    private int batchSize = 100;
    private OverflowPolicy overflowPolicy = OverflowPolicy.BLOCK;
    private long queueOfferTimeoutMillis = 200L;
    private long shutdownTimeoutMillis = 5000L;
    private Retention retention = new Retention();
    private DeadLetter deadLetter = new DeadLetter();
    private Cache cache = new Cache();
    private Config config = new Config();
    private TableAudit tableAudit = new TableAudit();
    private long refreshIntervalMillis = 0L;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getBasePackages() { return basePackages; }
    public void setBasePackages(String basePackages) { this.basePackages = basePackages; }
    public DeliveryPolicy getDeliveryPolicy() { return deliveryPolicy; }
    public void setDeliveryPolicy(DeliveryPolicy deliveryPolicy) { this.deliveryPolicy = deliveryPolicy; }
    public boolean isAsync() { return async; }
    public void setAsync(boolean async) { this.async = async; }
    public int getQueueCapacity() { return queueCapacity; }
    public void setQueueCapacity(int queueCapacity) { this.queueCapacity = queueCapacity; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    public OverflowPolicy getOverflowPolicy() { return overflowPolicy; }
    public void setOverflowPolicy(OverflowPolicy overflowPolicy) { this.overflowPolicy = overflowPolicy; }
    public long getQueueOfferTimeoutMillis() { return queueOfferTimeoutMillis; }
    public void setQueueOfferTimeoutMillis(long queueOfferTimeoutMillis) {
        this.queueOfferTimeoutMillis = queueOfferTimeoutMillis;
    }
    public long getShutdownTimeoutMillis() { return shutdownTimeoutMillis; }
    public void setShutdownTimeoutMillis(long shutdownTimeoutMillis) { this.shutdownTimeoutMillis = shutdownTimeoutMillis; }
    public Retention getRetention() { return retention; }
    public void setRetention(Retention retention) { this.retention = retention; }
    public DeadLetter getDeadLetter() { return deadLetter; }
    public void setDeadLetter(DeadLetter deadLetter) { this.deadLetter = deadLetter; }
    public Cache getCache() { return cache; }
    public void setCache(Cache cache) { this.cache = cache; }
    public Config getConfig() { return config; }
    public void setConfig(Config config) { this.config = config; }
    public TableAudit getTableAudit() { return tableAudit; }
    public void setTableAudit(TableAudit tableAudit) { this.tableAudit = tableAudit; }
    /** 快照周期刷新间隔（毫秒）；0 表示不启动定时刷新，仍可手工调用 SnapshotRefresher。 */
    public long getRefreshIntervalMillis() { return refreshIntervalMillis; }
    public void setRefreshIntervalMillis(long refreshIntervalMillis) {
        this.refreshIntervalMillis = refreshIntervalMillis;
    }

    public static class Retention {
        private int days = 180;
        public int getDays() { return days; }
        public void setDays(int days) { this.days = days; }
    }

    public static class DeadLetter {
        private String path = "audit-dead-letter.log";
        private long maxBytes = 10L * 1024 * 1024;
        private int maxBackups = 2;
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
        public long getMaxBytes() { return maxBytes; }
        public void setMaxBytes(long maxBytes) { this.maxBytes = maxBytes; }
        public int getMaxBackups() { return maxBackups; }
        public void setMaxBackups(int maxBackups) { this.maxBackups = maxBackups; }
    }

    /** 各类有界缓存容量；0 表示关闭缓存。 */
    public static class Cache {
        private int matchCandidates = 4096;
        private int tenantViews = 1024;
        private int expressions = 4096;
        private int dbComparators = 8192;
        public int getMatchCandidates() { return matchCandidates; }
        public void setMatchCandidates(int matchCandidates) { this.matchCandidates = matchCandidates; }
        public int getTenantViews() { return tenantViews; }
        public void setTenantViews(int tenantViews) { this.tenantViews = tenantViews; }
        public int getExpressions() { return expressions; }
        public void setExpressions(int expressions) { this.expressions = expressions; }
        public int getDbComparators() { return dbComparators; }
        public void setDbComparators(int dbComparators) { this.dbComparators = dbComparators; }
    }

    /** 表级审计全局配置。 */
    public static class TableAudit {
        private int maxRows = 100;
        public int getMaxRows() { return maxRows; }
        public void setMaxRows(int maxRows) { this.maxRows = maxRows; }
    }

    public static class Config {
        private boolean dbEnabled = false;
        public boolean isDbEnabled() { return dbEnabled; }
        public void setDbEnabled(boolean dbEnabled) { this.dbEnabled = dbEnabled; }
    }
}
