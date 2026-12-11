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
