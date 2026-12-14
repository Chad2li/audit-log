package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;

import java.util.List;

public interface AuditDispatcher {
    void dispatch(AuditEvent event);

    default void dispatchAll(List<AuditEvent> events) {
        if (events == null) {
            return;
        }
        for (AuditEvent event : events) {
            dispatch(event);
        }
    }

    default void shutdown(long timeoutMillis) { }
}
