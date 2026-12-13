package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.aop.AuditAdvisorFactory;
import io.github.chad2li.audit.core.aop.AuditMethodInterceptor;
import io.github.chad2li.audit.core.engine.AuditEngine;
import org.springframework.aop.Advisor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 仅当配置了 audit.base-packages 时装配 AOP Advisor。
 */
@AutoConfiguration
@EnableAspectJAutoProxy(proxyTargetClass = true)
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditAdvisorAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @Conditional(AuditBasePackagesCondition.class)
    public Advisor auditAdvisor(AuditEngine engine, AuditProperties properties) {
        return AuditAdvisorFactory.create(properties.getBasePackages(),
                new AuditMethodInterceptor(engine));
    }
}

class AuditBasePackagesCondition implements Condition {
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        String basePackages = Binder.get(context.getEnvironment())
                .bind("audit.base-packages", Bindable.of(String.class))
                .orElse(null);
        return basePackages != null && !basePackages.trim().isEmpty();
    }
}
