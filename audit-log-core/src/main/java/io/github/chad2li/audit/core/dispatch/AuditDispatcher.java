package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;

public interface AuditDispatcher {
    void dispatch(AuditEvent event);
    default void shutdown(long timeoutMillis) { }
}
