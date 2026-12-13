package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.storage.db.JdbcAuditCleaner;
import io.github.chad2li.audit.storage.db.JdbcAuditStore;
import io.github.chad2li.audit.storage.es.EsAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import io.github.chad2li.audit.storage.es.EsAuditStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 按 classpath 与 Bean 选择唯一审计存储。
 *
 * <p>候选来源：业务自定义的 {@link AuditStore} Bean，以及当前 classpath 上存在实现模块时
 * 注册的 {@link AuditStorageProvider}。候选为 0 或多于 1 时启动失败，不做隐式回退。</p>
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditStorageAutoConfiguration {
    static final String STORE_BEAN = "auditStore";
    static final String CLEANER_BEAN = "auditCleaner";

    /** 一个存储实现模块提供的候选。依赖不完整时 store/cleaner 为 null，并给出可读原因。 */
    interface AuditStorageProvider {
        String name();
        AuditStore store();
        AuditCleaner cleaner();
        /** store 可能是该实现实例的代理，因此按类型判断归属，而非引用相等。 */
        boolean supports(AuditStore store);
        String unavailableReason();
    }

    /**
     * 业务自定义的 store/cleaner 仍然作为候选，但统一通过 {@code auditStore}/{@code auditCleaner}
     * 这一唯一 @Primary Bean 暴露。这里去掉业务 Bean 上的 primary 标记，避免两个 primary 导致
     * 按类型注入报 NoUniqueBeanDefinitionException。
     */
    @Bean
    static BeanFactoryPostProcessor auditStoragePrimaryGuard() {
        return beanFactory -> {
            if (!(beanFactory instanceof BeanDefinitionRegistry)) {
                return;
            }
            BeanDefinitionRegistry registry = (BeanDefinitionRegistry) beanFactory;
            demotePrimary(beanFactory, registry, AuditStore.class, STORE_BEAN);
            demotePrimary(beanFactory, registry, AuditCleaner.class, CLEANER_BEAN);
        };
    }

    private static void demotePrimary(ConfigurableListableBeanFactory beanFactory,
                                      BeanDefinitionRegistry registry,
                                      Class<?> type, String selectorName) {
        for (String name : beanFactory.getBeanNamesForType(type, true, false)) {
            if (selectorName.equals(name)) {
                continue;
            }
            BeanDefinition definition = registry.getBeanDefinition(name);
            if (definition.isPrimary()) {
                definition.setPrimary(false);
            }
        }
    }

    @Bean(name = STORE_BEAN)
    @Primary
    public AuditStore auditStore(ConfigurableListableBeanFactory beanFactory,
                                 ObjectProvider<AuditStorageProvider> providers) {
        List<AuditStore> candidates = new ArrayList<AuditStore>();
        List<String> names = new ArrayList<String>();
        for (String name : beanFactory.getBeanNamesForType(AuditStore.class, true, false)) {
            if (STORE_BEAN.equals(name)) {
                continue;
            }
            AuditStore store = beanFactory.getBean(name, AuditStore.class);
            if (store != null) {
                candidates.add(store);
                names.add("bean:" + name);
            }
        }
        List<String> reasons = new ArrayList<String>();
        for (AuditStorageProvider provider : providers) {
            if (provider.store() != null) {
                candidates.add(provider.store());
                names.add(provider.name());
            } else if (provider.unavailableReason() != null) {
                reasons.add(provider.unavailableReason());
            }
        }
        if (candidates.isEmpty()) {
            StringBuilder message = new StringBuilder("No audit store found. ");
            for (String reason : reasons) {
                message.append(reason).append(' ');
            }
            message.append("Define an AuditStore bean or add exactly one storage module: ")
                    .append("audit-log-storage-db (requires JdbcTemplate) or ")
                    .append("audit-log-storage-es7/es8 (requires EsAuditClient).");
            throw new AuditConfigException(message.toString());
        }
        if (candidates.size() > 1) {
            throw new AuditConfigException("Multiple audit stores found: " + names
                    + ". Only one audit store implementation is allowed.");
        }
        if (!reasons.isEmpty()) {
            // 声明了某个存储实现但它的前置 Bean 不完整（如 storage-db 缺少 JdbcTemplate）：
            // 按“已选择该实现但依赖不完整”失败，不回退到其他实现。
            throw new AuditConfigException("Audit store " + names.get(0)
                    + " is selected but its configuration is incomplete: " + reasons
                    + " Remove the incomplete storage module or provide the missing beans.");
        }
        return candidates.get(0);
    }

    @Bean(name = CLEANER_BEAN)
    @Primary
    public AuditCleaner auditCleaner(AuditStore store,
                                     ConfigurableListableBeanFactory beanFactory,
                                     ObjectProvider<AuditStorageProvider> providers) {
        List<AuditCleaner> userCleaners = new ArrayList<AuditCleaner>();
        List<String> userNames = new ArrayList<String>();
        for (String name : beanFactory.getBeanNamesForType(AuditCleaner.class, true, false)) {
            if (CLEANER_BEAN.equals(name)) {
                continue;
            }
            AuditCleaner cleaner = beanFactory.getBean(name, AuditCleaner.class);
            if (cleaner != null) {
                userCleaners.add(cleaner);
                userNames.add(name);
            }
        }
        if (userCleaners.size() > 1) {
            throw new AuditConfigException("Multiple audit cleaners found: " + userNames
                    + ". Only one audit cleaner implementation is allowed.");
        }
        if (userCleaners.size() == 1) {
            return userCleaners.get(0);
        }
        for (AuditStorageProvider provider : providers) {
            if (provider.supports(store)) {
                return provider.cleaner();
            }
        }
        return null;
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.github.chad2li.audit.storage.db.JdbcAuditStore")
    static class JdbcStorageProviderConfiguration {
        @Bean
        AuditStorageProvider jdbcStorageProvider(ObjectProvider<JdbcTemplate> jdbc,
                                                 ObjectProvider<org.springframework.transaction.PlatformTransactionManager> txManager,
                                                 AuditProperties properties) {
            return new JdbcStorageProvider(jdbc.getIfAvailable(), txManager.getIfAvailable(),
                    properties.getRetention().getDays());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.github.chad2li.audit.storage.es.EsAuditStore")
    @EnableConfigurationProperties(EsAuditProperties.class)
    static class EsStorageProviderConfiguration {
        @Bean
        AuditStorageProvider esStorageProvider(ObjectProvider<EsAuditClient> client,
                                               EsAuditProperties esProperties,
                                               AuditProperties properties) {
            return new EsStorageProvider(client.getIfAvailable(), esProperties,
                    properties.getRetention().getDays());
        }
    }

    static final class JdbcStorageProvider implements AuditStorageProvider {
        private final AuditStore store;
        private final AuditCleaner cleaner;
        private final String unavailableReason;

        JdbcStorageProvider(JdbcTemplate jdbc,
                            org.springframework.transaction.PlatformTransactionManager transactionManager,
                            int retentionDays) {
            if (jdbc == null) {
                this.store = null;
                this.cleaner = null;
                this.unavailableReason = "audit-log-storage-db is on the classpath but no JdbcTemplate bean exists; "
                        + "add spring-boot-starter-jdbc.";
            } else {
                this.store = new JdbcAuditStore(jdbc, transactionManager);
                this.cleaner = new JdbcAuditCleaner(jdbc, retentionDays);
                this.unavailableReason = null;
            }
        }

        @Override public String name() { return "db"; }
        @Override public AuditStore store() { return store; }
        @Override public AuditCleaner cleaner() { return cleaner; }
        @Override public boolean supports(AuditStore candidate) { return candidate instanceof JdbcAuditStore; }
        @Override public String unavailableReason() { return unavailableReason; }
    }

    static final class EsStorageProvider implements AuditStorageProvider {
        private final AuditStore store;
        private final AuditCleaner cleaner;
        private final String unavailableReason;

        EsStorageProvider(EsAuditClient client, EsAuditProperties properties, int retentionDays) {
            if (client == null) {
                this.store = null;
                this.cleaner = null;
                // storage-es 是抽象模块，es7/es8 才是用户选择的实现。只有实现模块存在时才把
                // “缺少 EsAuditClient” 视为配置不完整，避免抽象模块单独出现时误报。
                this.unavailableReason = esImplementationPresent()
                        ? "audit-log-storage-es7/es8 is on the classpath but no EsAuditClient bean exists; "
                        + "check the elasticsearch client configuration."
                        : null;
            } else {
                this.store = new EsAuditStore(client, properties);
                this.cleaner = new EsAuditCleaner(client, properties, retentionDays);
                this.unavailableReason = null;
            }
        }

        private static boolean esImplementationPresent() {
            ClassLoader classLoader = AuditStorageAutoConfiguration.class.getClassLoader();
            return ClassUtils.isPresent(
                    "io.github.chad2li.audit.storage.es7.Es7AuditClientAutoConfiguration", classLoader)
                    || ClassUtils.isPresent(
                    "io.github.chad2li.audit.storage.es8.Es8AuditClientAutoConfiguration", classLoader);
        }

        @Override public String name() { return "es"; }
        @Override public AuditStore store() { return store; }
        @Override public AuditCleaner cleaner() { return cleaner; }
        @Override public boolean supports(AuditStore candidate) { return candidate instanceof EsAuditStore; }
        @Override public String unavailableReason() { return unavailableReason; }
    }
}
