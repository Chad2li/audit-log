package io.github.chad2li.audit.storage.es;

import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EsRestClientsTest {
    @Test
    void rejectsNullProperties() {
        assertThrows(IllegalArgumentException.class, () -> EsRestClients.builder(null));
    }

    @Test
    void rejectsEmptyUris() {
        EsAuditProperties properties = new EsAuditProperties();
        properties.setUris(Collections.<String>emptyList());
        assertThrows(IllegalArgumentException.class, () -> EsRestClients.builder(properties));
    }

    @Test
    void buildsClientWithCredentialsAndTimeouts() {
        EsAuditProperties properties = new EsAuditProperties();
        properties.setUris(Collections.singletonList("http://127.0.0.1:19200"));
        properties.setUsername("elastic");
        properties.setPassword("secret");
        properties.setConnectTimeoutMillis(1500);
        properties.setSocketTimeoutMillis(2500);

        RestClient client = EsRestClients.build(properties);
        try {
            assertNotNull(client);
        } finally {
            try {
                client.close();
            } catch (java.io.IOException ignored) {
                // test cleanup
            }
        }
    }
}
