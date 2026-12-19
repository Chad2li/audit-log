package io.github.chad2li.audit.storage.es;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** ES 存储配置。 */
@ConfigurationProperties(prefix = "audit.es")
public class EsAuditProperties {
    /** ES 地址列表。 */
    private List<String> uris = new ArrayList<String>(Arrays.asList("http://127.0.0.1:9200"));
    private String username;
    private String password;
    /** 审计索引名，必须是小写 ES 索引名。 */
    private String index = "audit_log";
    /** 启动后首次写入时是否自动创建索引。 */
    private boolean autoCreateIndex = true;
    private int connectTimeoutMillis = 1000;
    private int socketTimeoutMillis = 30000;
    /** 清理时单批删除数量。 */
    private int cleanupBatchSize = 1000;
    /** ILM 配置（仅动态索引且 auto-create-index=true 时生效）。 */
    private Ilm ilm = new Ilm();
    /** 具体索引就绪缓存有效期（秒），小于等于 0 表示每次校验。 */
    private long indexCacheTtlSeconds = 300;

    /** ILM 策略配置。 */
    public static class Ilm {
        private boolean enabled = true;
        /** 为空时推导为 {@code <base>-policy}。 */
        private String policyName;
        /** 完整 ILM 策略请求体 JSON（含 policy）；为空时按清理保留天数生成默认策略且不覆盖已有策略。 */
        private String policyBody;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getPolicyName() {
            return policyName;
        }

        public void setPolicyName(String policyName) {
            this.policyName = policyName;
        }

        public String getPolicyBody() {
            return policyBody;
        }

        public void setPolicyBody(String policyBody) {
            this.policyBody = policyBody;
        }
    }

    public List<String> getUris() {
        return uris;
    }

    public void setUris(List<String> uris) {
        this.uris = uris;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getIndex() {
        return index;
    }

    public void setIndex(String index) {
        this.index = index;
    }

    public boolean isAutoCreateIndex() {
        return autoCreateIndex;
    }

    public void setAutoCreateIndex(boolean autoCreateIndex) {
        this.autoCreateIndex = autoCreateIndex;
    }

    public int getConnectTimeoutMillis() {
        return connectTimeoutMillis;
    }

    public void setConnectTimeoutMillis(int connectTimeoutMillis) {
        this.connectTimeoutMillis = connectTimeoutMillis;
    }

    public int getSocketTimeoutMillis() {
        return socketTimeoutMillis;
    }

    public void setSocketTimeoutMillis(int socketTimeoutMillis) {
        this.socketTimeoutMillis = socketTimeoutMillis;
    }

    public int getCleanupBatchSize() {
        return cleanupBatchSize;
    }

    public void setCleanupBatchSize(int cleanupBatchSize) {
        this.cleanupBatchSize = cleanupBatchSize;
    }

    public Ilm getIlm() {
        return ilm;
    }

    public void setIlm(Ilm ilm) {
        this.ilm = ilm == null ? new Ilm() : ilm;
    }

    public long getIndexCacheTtlSeconds() {
        return indexCacheTtlSeconds;
    }

    public void setIndexCacheTtlSeconds(long indexCacheTtlSeconds) {
        this.indexCacheTtlSeconds = indexCacheTtlSeconds;
    }

    /**
     * 校验并返回索引名。ES 要求索引名小写、长度 1..255、以字母或数字开头，
     * 不能是 {@code .} 或 {@code ..}。
     *
     * @return 校验通过的索引名
     * @throws IllegalArgumentException 索引名非法
     */
    public String requireValidIndex() {
        String name = index;
        boolean valid = name != null
                && !name.isEmpty()
                && name.length() <= 255
                && !".".equals(name)
                && !"..".equals(name)
                && name.matches("^[a-z0-9][a-z0-9._-]*$");
        if (!valid) {
            throw new IllegalArgumentException("invalid elasticsearch index name: " + name);
        }
        return name;
    }
}
