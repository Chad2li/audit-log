package io.github.chad2li.audit.storage.es8;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import io.github.chad2li.audit.storage.es.EsRestClients;
import org.elasticsearch.client.RestClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** ES 8 客户端自动配置：提供可被业务覆盖的 {@link RestClient}、{@link ElasticsearchClient} 与 {@link EsAuditClient}。 */
@AutoConfiguration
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
        return EsRestClients.build(properties);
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
    public EsAuditClient es8AuditClient(ElasticsearchClient client, ObjectProvider<RestClient> restClients) {
        RestClient restClient;
        try {
            restClient = ElasticsearchJavaEsAuditClient.extractRestClient(client);
        } catch (IllegalStateException e) {
            restClient = restClients.getIfAvailable();
            if (restClient == null) {
                throw e;
            }
        }
        return new ElasticsearchJavaEsAuditClient(client, restClient);
    }
}
