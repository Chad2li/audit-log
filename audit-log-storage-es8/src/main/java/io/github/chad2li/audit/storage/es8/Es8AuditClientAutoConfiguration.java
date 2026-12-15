package io.github.chad2li.audit.storage.es8;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** ES 8 客户端自动配置：提供可被业务覆盖的 {@link RestClient}、{@link ElasticsearchClient} 与 {@link EsAuditClient}。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnClass({RestClient.class, ElasticsearchClient.class})
@AutoConfigureBefore(name = {
        "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchClientAutoConfiguration",
        "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchRestClientAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchDataAutoConfiguration"
})
@EnableConfigurationProperties(EsAuditProperties.class)
public class Es8AuditClientAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean({RestClient.class, ElasticsearchClient.class})
    public RestClient auditEsRestClient(EsAuditProperties properties) {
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
        return builder.build();
    }

    // ElasticsearchClient 在 8.19 起实现 Closeable，Spring 推断 destroyMethod 会在容器关闭时
    // 连带关闭宿主 RestClient；REST 客户端生命周期由 RestClient Bean 自行管理。
    @Bean(destroyMethod = "")
    @ConditionalOnMissingBean
    public ElasticsearchClient auditEsElasticsearchClient(RestClient restClient,
                                                         ObjectProvider<JsonpMapper> mapperProvider) {
        JsonpMapper mapper = mapperProvider.getIfAvailable(JacksonJsonpMapper::new);
        return new ElasticsearchClient(new RestClientTransport(restClient, mapper));
    }

    @Bean
    @ConditionalOnMissingBean
    public EsAuditClient es8AuditClient(ElasticsearchClient client) {
        return new ElasticsearchJavaEsAuditClient(client);
    }
}
