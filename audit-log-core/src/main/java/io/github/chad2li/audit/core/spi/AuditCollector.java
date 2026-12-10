package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.engine.CollectContext;

public interface AuditCollector {
    String key();
    Object collect(CollectContext context);
    default Object collect(CollectContext context, Object[] args) { return collect(context); }
}
