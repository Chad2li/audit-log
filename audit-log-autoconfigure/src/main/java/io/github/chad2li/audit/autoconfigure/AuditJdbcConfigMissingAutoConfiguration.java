package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * 配置了数据库配置源但未引入 audit-log-config-db 时启动失败。
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnMissingClass("io.github.chad2li.audit.config.db.JdbcAuditConfigSource")
public class AuditJdbcConfigMissingAutoConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "audit.config", name = "db-enabled", havingValue = "true")
    public AuditConfigSource jdbcAuditConfigSourceMissing() {
        throw new AuditConfigException(
                "audit.config.db-enabled=true requires audit-log-config-db on the classpath");
    }
}
