package io.github.chad2li.audit.intercept.mybatis;

import io.github.chad2li.audit.core.engine.TableAuditEngine;
import io.github.chad2li.audit.core.spi.DbValueComparatorRegistry;
import org.apache.ibatis.plugin.Interceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * MyBatis 变更捕获装配，模块自身注册；仅当 MyBatis 在 classpath 上时生效。
 */
@AutoConfiguration
@AutoConfigureAfter(name = "io.github.chad2li.audit.autoconfigure.AuditCoreAutoConfiguration")
@ConditionalOnClass({Interceptor.class, MybatisDbChangeInterceptor.class})
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MybatisAuditAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public MybatisDbChangeInterceptor mybatisDbChangeInterceptor(
            DbValueComparatorRegistry comparatorRegistry, TableAuditEngine tableAuditEngine) {
        return new MybatisDbChangeInterceptor(comparatorRegistry, tableAuditEngine);
    }
}
