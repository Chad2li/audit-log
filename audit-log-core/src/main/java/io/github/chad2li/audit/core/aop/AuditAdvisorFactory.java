package io.github.chad2li.audit.core.aop;

import org.springframework.aop.Advisor;
import org.springframework.aop.aspectj.AspectJExpressionPointcut;
import org.springframework.aop.support.DefaultPointcutAdvisor;

public final class AuditAdvisorFactory {
    private AuditAdvisorFactory() { }

    public static Advisor create(String basePackages, AuditMethodInterceptor interceptor) {
        AspectJExpressionPointcut pointcut = new AspectJExpressionPointcut();
        pointcut.setExpression(AuditPackages.aspectJExpression(basePackages));
        return new DefaultPointcutAdvisor(pointcut, interceptor);
    }
}
