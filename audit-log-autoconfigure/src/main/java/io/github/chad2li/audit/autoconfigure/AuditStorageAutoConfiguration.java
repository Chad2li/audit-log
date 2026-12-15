package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.core.spi.AuditStorageProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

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

    /** 一次性完成的存储候选选择结果，按 provider id 绑定对应的 cleaner。 */
    static final class AuditStorageSelection {
        private final AuditStore store;
        private final String selectedName;
        private final String providerId;

        AuditStorageSelection(AuditStore store, String selectedName, String providerId) {
            this.store = store;
            this.selectedName = selectedName;
            this.providerId = providerId;
        }

        AuditStore store() { return store; }
        String selectedName() { return selectedName; }
        String providerId() { return providerId; }
    }

    @Bean
    public AuditStorageSelection auditStorageSelection(ConfigurableListableBeanFactory beanFactory,
                                                       ObjectProvider<AuditStorageProvider> providers) {
        List<AuditStorageProvider> providerList = new ArrayList<AuditStorageProvider>();
        List<String> ids = new ArrayList<String>();
        for (AuditStorageProvider provider : providers) {
            if (provider == null) {
                continue;
            }
            String id = provider.id();
            if (id == null || id.trim().isEmpty()) {
                throw new AuditConfigException("AuditStorageProvider id must not be blank: "
                        + provider.getClass().getName());
            }
            if (ids.contains(id)) {
                throw new AuditConfigException("Duplicate AuditStorageProvider id: " + id);
            }
            ids.add(id);
            providerList.add(provider);
        }

        List<AuditStore> candidates = new ArrayList<AuditStore>();
        List<String> names = new ArrayList<String>();
        List<String> providerIds = new ArrayList<String>();
        for (String name : beanFactory.getBeanNamesForType(AuditStore.class, true, false)) {
            if (STORE_BEAN.equals(name)) {
                continue;
            }
            AuditStore store = beanFactory.getBean(name, AuditStore.class);
            if (store != null) {
                candidates.add(store);
                names.add("bean:" + name);
                providerIds.add(null);
            }
        }
        List<String> reasons = new ArrayList<String>();
        for (AuditStorageProvider provider : providerList) {
            if (provider.store() != null) {
                candidates.add(provider.store());
                names.add(provider.id());
                providerIds.add(provider.id());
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
        return new AuditStorageSelection(candidates.get(0), names.get(0), providerIds.get(0));
    }

    @Bean(name = STORE_BEAN)
    @Primary
    public AuditStore auditStore(AuditStorageSelection selection) {
        return selection.store();
    }

    @Bean(name = CLEANER_BEAN)
    @Primary
    public AuditCleaner auditCleaner(AuditStorageSelection selection,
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
        String providerId = selection.providerId();
        if (providerId == null) {
            return null;
        }
        for (AuditStorageProvider provider : providers) {
            if (provider != null && providerId.equals(provider.id())) {
                return provider.cleaner();
            }
        }
        return null;
    }

}
