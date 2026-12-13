package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.config.annotation.AnnotationAuditConfigSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * 注解配置源装配：@AuditItem / @AuditRule 的收集与注册。
 */
@AutoConfiguration
@ConditionalOnClass(AnnotationAuditConfigSource.class)
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditAnnotationAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AnnotationAuditConfigSource annotationAuditConfigSource() {
        return new AnnotationAuditConfigSource();
    }

    @Bean
    public static BeanPostProcessor auditAnnotationRegistrar(AuditProperties properties,
                                                             AnnotationAuditConfigSource source) {
        return new AuditAnnotationRegistrar(properties, source);
    }
}
