package io.github.chad2li.audit.core.aop;

import org.springframework.aop.Advisor;
import org.springframework.aop.aspectj.AspectJExpressionPointcut;
import org.springframework.aop.support.DefaultPointcutAdvisor;

public final class AuditAdvisorFactory {
    private AuditAdvisorFactory() { }

    public static Advisor create(String basePackages, AuditMethodInterceptor interceptor) {
        if (basePackages == null || basePackages.trim().isEmpty()) {
            throw new IllegalArgumentException("audit base packages must not be empty");
        }
        String[] packages = basePackages.split(",");
        StringBuilder expression = new StringBuilder();
        for (int i = 0; i < packages.length; i++) {
            String pkg = packages[i].trim();
            if (pkg.isEmpty()) {
                continue;
            }
            if (expression.length() > 0) {
                expression.append(" || ");
            }
            expression.append("execution(* ").append(pkg).append("..*.*(..))");
        }
        AspectJExpressionPointcut pointcut = new AspectJExpressionPointcut();
        pointcut.setExpression(expression.toString());
        return new DefaultPointcutAdvisor(pointcut, interceptor);
    }
}
