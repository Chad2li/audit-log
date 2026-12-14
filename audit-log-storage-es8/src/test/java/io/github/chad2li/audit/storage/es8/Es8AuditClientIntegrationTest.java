package io.github.chad2li.audit.storage.es8;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.GetResponse;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.storage.es.EsAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import io.github.chad2li.audit.storage.es.EsAuditStore;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 需要真实 ES 8：-Daudit.test.es.uri=http://127.0.0.1:9200。 */
class Es8AuditClientIntegrationTest {
    private static final String INDEX = "audit_log_it_es8";
    private static final String EVENT_ID = "es8-it-1";

    private static RestClientTransport transport;
    private static ElasticsearchClient client;
    private static EsAuditStore store;
    private static EsAuditProperties properties;

    @BeforeAll
    static void setUp() throws Exception {
        String uri = System.getProperty("audit.test.es.uri");
        Assumptions.assumeTrue(uri != null && !uri.trim().isEmpty(), "audit.test.es.uri not set");
        RestClient restClient = RestClient.builder(HttpHost.create(uri)).build();
        transport = new RestClientTransport(restClient, new JacksonJsonpMapper());
        client = new ElasticsearchClient(transport);
        try {
            Assumptions.assumeTrue(client.ping().value(), "elasticsearch not reachable at " + uri);
        } catch (Exception e) {
            Assumptions.assumeTrue(false, "elasticsearch not reachable at " + uri + ": " + e);
        }
        try {
            client.indices().delete(d -> d.index(INDEX));
        } catch (Exception ignored) {
            // index does not exist yet
        }
        properties = new EsAuditProperties();
        properties.setUris(Collections.singletonList(uri));
        properties.setIndex(INDEX);
        store = new EsAuditStore(new ElasticsearchJavaEsAuditClient(client), properties);
    }

    @AfterAll
    static void tearDown() throws IOException {
        if (client != null) {
            try {
                client.indices().delete(d -> d.index(INDEX));
            } catch (Exception ignored) {
                // ignore
            }
        }
        if (transport != null) {
            transport.close();
        }
    }

    @Test
    void writesAndCleansExpired() throws IOException {
        AuditEvent event = new AuditEvent();
        event.setEventId(EVENT_ID);
        event.setTitle("es8-it");
        event.setTargetType(AuditEvent.TARGET_TYPE_DB);
        event.setContentSchemaVersion(2);
        Map<String, Object> keys = new java.util.LinkedHashMap<String, Object>();
        keys.put("id", 42L);
        keys.put("user_code", "U001");
        event.setTargetKeyJson(keys);
        Map<String, Object> content = new java.util.LinkedHashMap<String, Object>();
        content.put("table", "t_user");
        content.put("operation", "UPDATE");
        Map<String, Object> original = new java.util.LinkedHashMap<String, Object>();
        original.put("id", 42L);
        original.put("name", "张三");
        Map<String, Object> update = new java.util.LinkedHashMap<String, Object>();
        update.put("name", "李四");
        content.put("original", original);
        content.put("update", update);
        event.setContentJson(content);
        event.setCreatedAt(System.currentTimeMillis() - 200L * 86400000L);

        store.write(Collections.singletonList(event));
        client.indices().refresh(r -> r.index(INDEX));

        GetResponse<Map> written = client.get(g -> g.index(INDEX).id(EVENT_ID), Map.class);
        assertTrue(written.found());
        assertEquals(EVENT_ID, written.source().get("eventId"));
        assertEquals("es8-it", written.source().get("title"));
        assertEquals("DB", written.source().get("targetType"));
        assertEquals(Integer.valueOf(2), written.source().get("contentSchemaVersion"));
        Map<?, ?> storedKeys = (Map<?, ?>) written.source().get("targetKeyJson");
        assertEquals(42L, ((Number) storedKeys.get("id")).longValue());
        assertEquals("U001", storedKeys.get("user_code"));
        Map<?, ?> storedContent = (Map<?, ?>) written.source().get("contentJson");
        assertEquals("t_user", storedContent.get("table"));
        assertEquals("UPDATE", storedContent.get("operation"));
        assertEquals("李四", ((Map<?, ?>) storedContent.get("update")).get("name"));

        event.setTitle("es8-it-rewrite");
        store.write(Collections.singletonList(event));
        client.indices().refresh(r -> r.index(INDEX));
        assertEquals("es8-it-rewrite",
                client.get(g -> g.index(INDEX).id(EVENT_ID), Map.class).source().get("title"));
        long count = client.count(c -> c.index(INDEX)
                .query(q -> q.term(t -> t.field("eventId").value(EVENT_ID)))).count();
        assertEquals(1L, count);

        EsAuditCleaner cleaner = new EsAuditCleaner(new ElasticsearchJavaEsAuditClient(client), properties, 180);
        CleanResult result = cleaner.cleanExpired();
        assertTrue(result.getDeleted() >= 1, "deleted=" + result.getDeleted());

        client.indices().refresh(r -> r.index(INDEX));
        assertFalse(client.exists(e -> e.index(INDEX).id(EVENT_ID)).value());
    }
}
