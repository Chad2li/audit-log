package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.model.AuditEvent;

public interface AuditFailureHandler {
    void handle(AuditEvent event, Throwable error);
}
