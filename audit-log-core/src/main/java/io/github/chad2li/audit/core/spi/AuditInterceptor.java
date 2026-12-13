package io.github.chad2li.audit.core.spi;

public interface AuditInterceptor {
    Object intercept(AuditInvocation invocation) throws Throwable;
}
