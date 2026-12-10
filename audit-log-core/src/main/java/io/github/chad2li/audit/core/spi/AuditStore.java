package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.model.AuditEvent;

import java.util.List;

public interface AuditStore {
    void write(List<AuditEvent> events);
}
