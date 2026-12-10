package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.model.AuditSubject;

public interface AuditContextProvider {
    AuditSubject current();
}
