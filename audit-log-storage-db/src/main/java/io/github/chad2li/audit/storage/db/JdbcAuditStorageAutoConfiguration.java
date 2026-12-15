package io.github.chad2li.audit.storage.db;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.AuditStorageProvider;
import io.github.chad2li.audit.core.spi.AuditStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 暴露 JDBC 审计存储 provider；缺少 JdbcTemplate 时仍注册 provider 并给出可读原因，
 * 由核心自动配置统一完成唯一存储选择与 fail-fast。
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class JdbcAuditStorageAutoConfiguration {

    @Bean
    public AuditStorageProvider jdbcStorageProvider(ObjectProvider<JdbcTemplate> jdbc,
                                                    ObjectProvider<PlatformTransactionManager> txManager,
                                                    org.springframework.core.env.Environment environment) {
        int retentionDays = org.springframework.boot.context.properties.bind.Binder.get(environment)
                .bind("audit.retention.days", Integer.class).orElse(180);
        return new JdbcStorageProvider(jdbc.getIfAvailable(), txManager.getIfAvailable(), retentionDays);
    }

    static final class JdbcStorageProvider implements AuditStorageProvider {
        private final AuditStore store;
        private final AuditCleaner cleaner;
        private final String unavailableReason;

        JdbcStorageProvider(JdbcTemplate jdbc, PlatformTransactionManager transactionManager, int retentionDays) {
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

        @Override public String id() { return "db"; }
        @Override public AuditStore store() { return store; }
        @Override public AuditCleaner cleaner() { return cleaner; }
        @Override public String unavailableReason() { return unavailableReason; }
    }
}
