package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.config.annotation.AnnotationAuditConfigSource;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.util.ClassUtils;

class AuditAnnotationRegistrar implements BeanPostProcessor {
    private static final String SELF_PACKAGE = "io.github.chad2li.audit.";

    private final AuditProperties properties;
    private final AnnotationAuditConfigSource source;

    AuditAnnotationRegistrar(AuditProperties properties, AnnotationAuditConfigSource source) {
        this.properties = properties;
        this.source = source;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean == null) {
            return bean;
        }
        Class<?> type = ClassUtils.getUserClass(bean);
        String name = type.getName();
        if (name.startsWith(SELF_PACKAGE)) {
            return bean;
        }
        String basePackages = properties.getBasePackages();
        if (basePackages == null || basePackages.trim().isEmpty()) {
            return bean;
        }
        for (String prefix : basePackages.split(",")) {
            String trimmed = prefix.trim();
            if (!trimmed.isEmpty() && name.startsWith(trimmed)) {
                source.register(bean);
                break;
            }
        }
        return bean;
    }
}
