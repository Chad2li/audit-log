package io.github.chad2li.audit.storage.es7;

import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import io.github.chad2li.audit.storage.es.EsRestClients;
import org.elasticsearch.client.RestHighLevelClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** ES 7 客户端自动配置：提供可被业务覆盖的 {@link RestHighLevelClient} 与 {@link EsAuditClient}。 */
@AutoConfiguration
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
        return new RestHighLevelClient(EsRestClients.builder(properties));
    }

    @Bean
    @ConditionalOnMissingBean
    public EsAuditClient es7AuditClient(RestHighLevelClient client) {
        return new RestHighLevelEsAuditClient(client);
    }
}
