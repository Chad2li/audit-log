package io.github.chad2li.audit.core.aop;

import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.spi.AuditInterceptor;
import io.github.chad2li.audit.core.spi.AuditInvocation;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;

public class AuditMethodInterceptor implements MethodInterceptor {
    private final AuditInterceptor delegate;

    public AuditMethodInterceptor(AuditInterceptor delegate) {
        this.delegate = delegate;
    }

    @Override
    public Object invoke(final MethodInvocation invocation) throws Throwable {
        final Class<?> targetClass = invocation.getThis() == null
                ? invocation.getMethod().getDeclaringClass() : AopUtils.getTargetClass(invocation.getThis());
        final MethodInfo methodInfo = MethodInfo.of(targetClass, invocation.getMethod());
        if (!delegate.supports(methodInfo)) {
            return invocation.proceed();
        }
        return delegate.intercept(new AuditInvocation() {
            @Override public MethodInfo method() { return methodInfo; }
            @Override public Object[] args() { return invocation.getArguments(); }
            @Override public Object proceed() throws Throwable { return invocation.proceed(); }
        });
    }
}
