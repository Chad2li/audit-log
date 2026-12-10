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
    private long shutdownTimeoutMillis = 5000L;
    private Retention retention = new Retention();
    private DeadLetter deadLetter = new DeadLetter();
    private Config config = new Config();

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
    public long getShutdownTimeoutMillis() { return shutdownTimeoutMillis; }
    public void setShutdownTimeoutMillis(long shutdownTimeoutMillis) { this.shutdownTimeoutMillis = shutdownTimeoutMillis; }
    public Retention getRetention() { return retention; }
    public void setRetention(Retention retention) { this.retention = retention; }
    public DeadLetter getDeadLetter() { return deadLetter; }
    public void setDeadLetter(DeadLetter deadLetter) { this.deadLetter = deadLetter; }
    public Config getConfig() { return config; }
    public void setConfig(Config config) { this.config = config; }

    public static class Retention {
        private int days = 180;
        public int getDays() { return days; }
        public void setDays(int days) { this.days = days; }
    }

    public static class DeadLetter {
        private String path = "audit-dead-letter.log";
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
    }

    public static class Config {
        private boolean dbEnabled = false;
        public boolean isDbEnabled() { return dbEnabled; }
        public void setDbEnabled(boolean dbEnabled) { this.dbEnabled = dbEnabled; }
    }
}
