package io.github.chad2li.audit.config.annotation;

import io.github.chad2li.audit.core.aop.AuditPackages;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * 启动期扫描业务 Bean 上的审计注解，注册到 {@link AnnotationAuditConfigSource}。
 */
class AuditAnnotationRegistrar implements BeanPostProcessor {

    private final String basePackages;
    private final AnnotationAuditConfigSource source;

    AuditAnnotationRegistrar(String basePackages, AnnotationAuditConfigSource source) {
        this.basePackages = basePackages;
        this.source = source;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean == null) {
            return bean;
        }
        Class<?> type = AopUtils.getTargetClass(bean);
        if (type == null || AuditPackages.isOwnPackage(type.getName())) {
            return bean;
        }
        if (AuditPackages.matches(type.getName(), basePackages)) {
            source.register(bean);
        }
        return bean;
    }
}
