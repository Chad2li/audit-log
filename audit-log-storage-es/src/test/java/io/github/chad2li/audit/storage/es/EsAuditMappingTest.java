package io.github.chad2li.audit.storage.es;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class EsAuditMappingTest {
    @Test
    void loadsMapping() {
        String json = EsAuditMapping.load();

        assertTrue(json.contains("\"createdAt\""));
        assertTrue(json.contains("\"epoch_millis\""));
        assertTrue(json.contains("\"eventId\""));
        assertTrue(json.contains("\"targetType\": {\"type\": \"keyword\"}"));
        assertTrue(json.contains("\"targetKeyJson\": {\"type\": \"flattened\"}"));
        assertTrue(!json.contains("\"targetKey\""));
        String mappings = EsAuditMapping.loadMappings();
        assertTrue(mappings.startsWith("{"), mappings);
        assertTrue(mappings.endsWith("}"), mappings);
        assertTrue(mappings.contains("\"properties\""), mappings);
        assertTrue(mappings.contains("\"createdAt\""), mappings);
        assertTrue(!mappings.contains("\"mappings\""), mappings);
    }
}
