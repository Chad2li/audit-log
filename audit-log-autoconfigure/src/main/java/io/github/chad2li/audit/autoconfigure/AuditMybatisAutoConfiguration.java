package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.DbChangeSource;
import io.github.chad2li.audit.core.spi.DbValueComparatorRegistry;
import io.github.chad2li.audit.intercept.mybatis.MybatisDbChangeInterceptor;
import io.github.chad2li.audit.intercept.mybatis.MybatisDbChangeSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * MyBatis 变更捕获装配，仅在 MyBatis 与拦截模块同时存在时生效。
 */
@AutoConfiguration
@ConditionalOnClass(name = {
        "org.apache.ibatis.plugin.Interceptor",
        "io.github.chad2li.audit.intercept.mybatis.MybatisDbChangeInterceptor"
})
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditMybatisAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public MybatisDbChangeInterceptor mybatisDbChangeInterceptor(
            DbValueComparatorRegistry comparatorRegistry) {
        return new MybatisDbChangeInterceptor(comparatorRegistry);
    }

    @Bean
    @ConditionalOnMissingBean(DbChangeSource.class)
    public DbChangeSource mybatisDbChangeSource() {
        return new MybatisDbChangeSource();
    }
}
