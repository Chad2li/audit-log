package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.config.annotation.AnnotationAuditConfigSource;
import io.github.chad2li.audit.config.annotation.PropertiesAuditConfigSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import java.util.Collections;
import java.util.List;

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
    @ConditionalOnMissingBean
    public PropertiesAuditConfigSource propertiesAuditConfigSource(Environment environment) {
        List<PropertiesAuditConfigSource.TableRule> rules = Binder.get(environment)
                .bind("audit.table-rules",
                        Bindable.listOf(PropertiesAuditConfigSource.TableRule.class))
                .orElse(Collections.<PropertiesAuditConfigSource.TableRule>emptyList());
        return new PropertiesAuditConfigSource(rules);
    }

    @Bean
    public static BeanPostProcessor auditAnnotationRegistrar(AuditProperties properties,
                                                             AnnotationAuditConfigSource source) {
        return new AuditAnnotationRegistrar(properties, source);
    }
}
