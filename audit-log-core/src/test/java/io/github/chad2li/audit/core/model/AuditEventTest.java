package io.github.chad2li.audit.core.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AuditEventTest {
    @Test
    void defaultsToSuccessAndSchemaVersion1() {
        AuditEvent e = new AuditEvent();
        assertEquals(AuditEvent.Status.SUCCESS, e.getStatus());
        assertEquals(1, e.getContentSchemaVersion());
        assertEquals("", e.getTenantId());
        assertNotNull(e.getEventId());
        assertNotNull(e.getContentJson());
    }
}
