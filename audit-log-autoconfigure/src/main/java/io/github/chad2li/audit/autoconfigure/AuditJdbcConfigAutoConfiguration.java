package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.config.db.JdbcAuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 数据库配置源装配。启用后缺少模块或 JdbcTemplate 均视为配置错误，启动即失败。
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditJdbcConfigAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.github.chad2li.audit.config.db.JdbcAuditConfigSource")
    static class JdbcConfigSourcePresent {
        @Bean
        @ConditionalOnProperty(prefix = "audit.config", name = "db-enabled", havingValue = "true")
        public AuditConfigSource jdbcAuditConfigSource(ObjectProvider<JdbcTemplate> jdbc) {
            JdbcTemplate template = jdbc.getIfAvailable();
            if (template == null) {
                throw new AuditConfigException("audit.config.db-enabled=true but no JdbcTemplate bean exists");
            }
            return new JdbcAuditConfigSource(template);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingClass("io.github.chad2li.audit.config.db.JdbcAuditConfigSource")
    @ConditionalOnProperty(prefix = "audit.config", name = "db-enabled", havingValue = "true")
    static class JdbcConfigSourceAbsent {
        @Bean
        public AuditConfigSource jdbcAuditConfigSourceMissing() {
            throw new AuditConfigException(
                    "audit.config.db-enabled=true requires audit-log-config-db on the classpath");
        }
    }
}
