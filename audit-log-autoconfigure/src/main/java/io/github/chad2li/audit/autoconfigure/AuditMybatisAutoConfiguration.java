package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.engine.TableAuditEngine;
import io.github.chad2li.audit.core.spi.DbValueComparatorRegistry;
import io.github.chad2li.audit.intercept.mybatis.MybatisDbChangeInterceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * MyBatis 变更捕获装配，仅在 MyBatis 与拦截模块同时存在时生效。
 */
@AutoConfiguration
@AutoConfigureAfter(AuditCoreAutoConfiguration.class)
@ConditionalOnClass(name = {
        "org.apache.ibatis.plugin.Interceptor",
        "io.github.chad2li.audit.intercept.mybatis.MybatisDbChangeInterceptor"
})
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditMybatisAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public MybatisDbChangeInterceptor mybatisDbChangeInterceptor(
            DbValueComparatorRegistry comparatorRegistry, TableAuditEngine tableAuditEngine) {
        return new MybatisDbChangeInterceptor(comparatorRegistry, tableAuditEngine);
    }
}
