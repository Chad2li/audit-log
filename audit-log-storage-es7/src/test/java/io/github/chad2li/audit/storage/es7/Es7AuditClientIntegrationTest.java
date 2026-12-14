package io.github.chad2li.audit.storage.es7;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.storage.es.EsAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import io.github.chad2li.audit.storage.es.EsAuditStore;
import org.apache.http.HttpHost;
import org.elasticsearch.ElasticsearchException;
import org.elasticsearch.action.admin.indices.delete.DeleteIndexRequest;
import org.elasticsearch.action.admin.indices.refresh.RefreshRequest;
import org.elasticsearch.action.get.GetRequest;
import org.elasticsearch.action.get.GetResponse;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.core.CountRequest;
import org.elasticsearch.index.query.QueryBuilders;
import org.elasticsearch.client.RestHighLevelClient;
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

/** 需要真实 ES 7：-Daudit.test.es.uri=http://127.0.0.1:9200。 */
class Es7AuditClientIntegrationTest {
    private static final String INDEX = "audit_log_it_es7";
    private static final String EVENT_ID = "es7-it-1";

    private static RestHighLevelClient client;
    private static EsAuditStore store;
    private static EsAuditProperties properties;

    @BeforeAll
    static void setUp() throws Exception {
        String uri = System.getProperty("audit.test.es.uri");
        Assumptions.assumeTrue(uri != null && !uri.trim().isEmpty(), "audit.test.es.uri not set");
        client = new RestHighLevelClient(RestClient.builder(HttpHost.create(uri)));
        try {
            Assumptions.assumeTrue(client.ping(RequestOptions.DEFAULT), "elasticsearch not reachable at " + uri);
        } catch (Exception e) {
            Assumptions.assumeTrue(false, "elasticsearch not reachable at " + uri + ": " + e);
        }
        try {
            client.indices().delete(new DeleteIndexRequest(INDEX), RequestOptions.DEFAULT);
        } catch (ElasticsearchException ignored) {
            // index does not exist yet
        }
        properties = new EsAuditProperties();
        properties.setUris(Collections.singletonList(uri));
        properties.setIndex(INDEX);
        store = new EsAuditStore(new RestHighLevelEsAuditClient(client), properties);
    }

    @AfterAll
    static void tearDown() throws IOException {
        if (client != null) {
            try {
                client.indices().delete(new DeleteIndexRequest(INDEX), RequestOptions.DEFAULT);
            } catch (Exception ignored) {
                // ignore
            }
            client.close();
        }
    }

    private static GetResponse get(String id) throws IOException {
        return client.get(new GetRequest(INDEX, id), RequestOptions.DEFAULT);
    }

    @Test
    void writesAndCleansExpired() throws IOException {
        AuditEvent event = new AuditEvent();
        event.setEventId(EVENT_ID);
        event.setTitle("es7-it");
        event.setTargetType(AuditEvent.TARGET_TYPE_DB);
        event.setContentSchemaVersion(2);
        java.util.Map<String, Object> keys = new java.util.LinkedHashMap<String, Object>();
        keys.put("id", 42L);
        keys.put("user_code", "U001");
        event.setTargetKeyJson(keys);
        java.util.Map<String, Object> content = new java.util.LinkedHashMap<String, Object>();
        content.put("table", "t_user");
        content.put("operation", "UPDATE");
        java.util.Map<String, Object> original = new java.util.LinkedHashMap<String, Object>();
        original.put("id", 42L);
        original.put("name", "张三");
        java.util.Map<String, Object> update = new java.util.LinkedHashMap<String, Object>();
        update.put("name", "李四");
        content.put("original", original);
        content.put("update", update);
        event.setContentJson(content);
        event.setCreatedAt(System.currentTimeMillis() - 200L * 86400000L);

        store.write(Collections.singletonList(event));
        client.indices().refresh(new RefreshRequest(INDEX), RequestOptions.DEFAULT);

        GetResponse written = get(EVENT_ID);
        assertTrue(written.isExists());
        assertEquals(EVENT_ID, written.getSourceAsMap().get("eventId"));
        assertEquals("es7-it", written.getSourceAsMap().get("title"));
        assertEquals("DB", written.getSourceAsMap().get("targetType"));
        assertEquals(Integer.valueOf(2), written.getSourceAsMap().get("contentSchemaVersion"));
        Map<?, ?> storedKeys = (Map<?, ?>) written.getSourceAsMap().get("targetKeyJson");
        assertEquals(42L, ((Number) storedKeys.get("id")).longValue());
        assertEquals("U001", storedKeys.get("user_code"));
        Map<?, ?> storedContent = (Map<?, ?>) written.getSourceAsMap().get("contentJson");
        assertEquals("t_user", storedContent.get("table"));
        assertEquals("UPDATE", storedContent.get("operation"));
        assertEquals("李四", ((Map<?, ?>) storedContent.get("update")).get("name"));

        event.setTitle("es7-it-rewrite");
        store.write(Collections.singletonList(event));
        client.indices().refresh(new RefreshRequest(INDEX), RequestOptions.DEFAULT);
        assertEquals("es7-it-rewrite", get(EVENT_ID).getSourceAsMap().get("title"));
        CountRequest countRequest = new CountRequest(INDEX).query(QueryBuilders.termQuery("eventId", EVENT_ID));
        assertEquals(1L, client.count(countRequest, RequestOptions.DEFAULT).getCount());

        EsAuditCleaner cleaner = new EsAuditCleaner(new RestHighLevelEsAuditClient(client), properties, 180);
        CleanResult result = cleaner.cleanExpired();
        assertTrue(result.getDeleted() >= 1, "deleted=" + result.getDeleted());

        assertFalse(get(EVENT_ID).isExists());
    }
}
