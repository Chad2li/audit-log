package io.github.chad2li.audit.storage.es;

import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;

import java.util.List;

/**
 * ES7/ES8 共用的低层 RestClient 构建逻辑：地址解析、基本认证与超时配置。
 *
 * <p>本类仅使用两个版本都提供的低层客户端 API，客户端依赖由宿主模块提供
 * （storage-es 中声明为 provided，不传递版本）。</p>
 */
public final class EsRestClients {
    private EsRestClients() {
    }

    public static RestClientBuilder builder(EsAuditProperties properties) {
        if (properties == null) {
            throw new IllegalArgumentException("EsAuditProperties must not be null");
        }
        List<String> uris = properties.getUris();
        if (uris == null || uris.isEmpty()) {
            throw new IllegalArgumentException("audit.es.uris must contain at least one address");
        }
        HttpHost[] hosts = new HttpHost[uris.size()];
        for (int i = 0; i < uris.size(); i++) {
            hosts[i] = HttpHost.create(uris.get(i));
        }
        RestClientBuilder builder = RestClient.builder(hosts);
        String username = properties.getUsername();
        if (username != null && !username.isEmpty()) {
            final BasicCredentialsProvider credentials = new BasicCredentialsProvider();
            credentials.setCredentials(AuthScope.ANY,
                    new UsernamePasswordCredentials(username, properties.getPassword()));
            builder.setHttpClientConfigCallback(httpClient ->
                    httpClient.setDefaultCredentialsProvider(credentials));
        }
        builder.setRequestConfigCallback(requestConfig -> requestConfig
                .setConnectTimeout(properties.getConnectTimeoutMillis())
                .setSocketTimeout(properties.getSocketTimeoutMillis()));
        return builder;
    }

    public static RestClient build(EsAuditProperties properties) {
        return builder(properties).build();
    }
}
