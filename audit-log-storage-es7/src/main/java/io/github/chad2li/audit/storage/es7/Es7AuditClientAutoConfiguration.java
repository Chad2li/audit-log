package io.github.chad2li.audit.storage.es7;

import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.elasticsearch.client.RestHighLevelClient;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** ES 7 客户端自动配置：提供可被业务覆盖的 {@link RestHighLevelClient} 与 {@link EsAuditClient}。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnClass(RestHighLevelClient.class)
@AutoConfigureBefore(name = {
        "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchRestClientAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchDataAutoConfiguration"
})
@EnableConfigurationProperties(EsAuditProperties.class)
public class Es7AuditClientAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    public RestHighLevelClient auditEsRestHighLevelClient(EsAuditProperties properties) {
        HttpHost[] hosts = new HttpHost[properties.getUris().size()];
        for (int i = 0; i < properties.getUris().size(); i++) {
            hosts[i] = HttpHost.create(properties.getUris().get(i));
        }
        RestClientBuilder builder = RestClient.builder(hosts);
        String username = properties.getUsername();
        if (username != null && !username.isEmpty()) {
            BasicCredentialsProvider credentials = new BasicCredentialsProvider();
            credentials.setCredentials(AuthScope.ANY,
                    new UsernamePasswordCredentials(username, properties.getPassword()));
            builder.setHttpClientConfigCallback(httpClient -> httpClient.setDefaultCredentialsProvider(credentials));
        }
        builder.setRequestConfigCallback(requestConfig -> requestConfig
                .setConnectTimeout(properties.getConnectTimeoutMillis())
                .setSocketTimeout(properties.getSocketTimeoutMillis()));
        return new RestHighLevelClient(builder);
    }

    @Bean
    @ConditionalOnMissingBean
    public EsAuditClient es7AuditClient(RestHighLevelClient client) {
        return new RestHighLevelEsAuditClient(client);
    }
}
