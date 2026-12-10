package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.model.MethodInfo;

public interface AuditInterceptor {
    boolean supports(MethodInfo method);
    Object intercept(AuditInvocation invocation) throws Throwable;
}
