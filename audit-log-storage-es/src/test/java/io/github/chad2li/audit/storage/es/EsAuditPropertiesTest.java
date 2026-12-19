package io.github.chad2li.audit.storage.es;

import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EsAuditPropertiesTest {
    @Test
    void defaults() {
        EsAuditProperties p = new EsAuditProperties();

        assertEquals(Collections.singletonList("http://127.0.0.1:9200"), p.getUris());
        assertEquals("audit_log", p.getIndex());
        assertTrue(p.isAutoCreateIndex());
        assertEquals(1000, p.getConnectTimeoutMillis());
        assertEquals(30000, p.getSocketTimeoutMillis());
        assertEquals(1000, p.getCleanupBatchSize());
        assertTrue(p.getIlm().isEnabled());
        assertEquals(null, p.getIlm().getPolicyName());
        assertEquals(null, p.getIlm().getPolicyBody());
        assertEquals(300L, p.getIndexCacheTtlSeconds());
    }

    @Test
    void rejectsInvalidIndexNames() {
        StringBuilder tooLong = new StringBuilder();
        for (int i = 0; i < 256; i++) {
            tooLong.append('a');
        }
        String[] invalid = {"Audit_Log", "_audit", "-audit", ".", "..", tooLong.toString()};

        for (String index : invalid) {
            EsAuditProperties p = new EsAuditProperties();
            p.setIndex(index);
            assertThrows(IllegalArgumentException.class, p::requireValidIndex, index);
        }
    }

    @Test
    void acceptsValidIndexName() {
        EsAuditProperties p = new EsAuditProperties();
        p.setIndex("audit_log-2026.12");

        assertEquals("audit_log-2026.12", p.requireValidIndex());
    }
}
