package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.model.MethodInfo;

public interface AuditInvocation {
    MethodInfo method();
    Object[] args();
    Object proceed() throws Throwable;
}
