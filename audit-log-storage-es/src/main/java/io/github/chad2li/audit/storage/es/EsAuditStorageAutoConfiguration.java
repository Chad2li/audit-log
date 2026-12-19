package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.AuditStorageProvider;
import io.github.chad2li.audit.core.spi.AuditStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

/**
 * 暴露 Elasticsearch 审计存储 provider。storage-es 是抽象模块，es7/es8 才是实际客户端实现；
 * 实现模块在 classpath 但缺少 EsAuditClient 时报告配置不完整，抽象模块单独存在时忽略。
 */
@AutoConfiguration
@EnableConfigurationProperties(EsAuditProperties.class)
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class EsAuditStorageAutoConfiguration {

    @Bean
    public AuditStorageProvider esStorageProvider(ObjectProvider<EsAuditClient> client,
                                                  EsAuditProperties esProperties,
                                                  Environment environment,
                                                  ObjectProvider<EsIndexNameStrategy> strategies) {
        int retentionDays = org.springframework.boot.context.properties.bind.Binder.get(environment)
                .bind("audit.retention.days", Integer.class).orElse(180);
        EsIndexNameStrategy strategy = strategies.getIfAvailable(() -> new TemplateEsIndexNameStrategy(esProperties));
        return new EsStorageProvider(client.getIfAvailable(), esProperties, strategy, retentionDays);
    }

    static final class EsStorageProvider implements AuditStorageProvider {
        private final AuditStore store;
        private final AuditCleaner cleaner;
        private final String unavailableReason;

        EsStorageProvider(EsAuditClient client, EsAuditProperties properties,
                          EsIndexNameStrategy strategy, int retentionDays) {
            if (client == null) {
                this.store = null;
                this.cleaner = null;
                this.unavailableReason = esImplementationPresent()
                        ? "audit-log-storage-es7/es8 is on the classpath but no EsAuditClient bean exists; "
                        + "check the elasticsearch client configuration."
                        : null;
            } else {
                EsIndexNameStrategy effective = strategy == null
                        ? new TemplateEsIndexNameStrategy(properties) : strategy;
                this.store = new EsAuditStore(client, properties, effective, retentionDays);
                this.cleaner = new EsAuditCleaner(client, properties, retentionDays, effective);
                this.unavailableReason = null;
            }
        }

        private static boolean esImplementationPresent() {
            ClassLoader classLoader = EsAuditStorageAutoConfiguration.class.getClassLoader();
            return ClassUtils.isPresent(
                    "io.github.chad2li.audit.storage.es7.Es7AuditClientAutoConfiguration", classLoader)
                    || ClassUtils.isPresent(
                    "io.github.chad2li.audit.storage.es8.Es8AuditClientAutoConfiguration", classLoader);
        }

        @Override public String id() { return "es"; }
        @Override public AuditStore store() { return store; }
        @Override public AuditCleaner cleaner() { return cleaner; }
        @Override public String unavailableReason() { return unavailableReason; }
    }
}
