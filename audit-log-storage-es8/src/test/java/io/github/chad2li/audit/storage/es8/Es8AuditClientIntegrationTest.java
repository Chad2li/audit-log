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
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 需要真实 ES 8：-Daudit.test.es.uri=http://127.0.0.1:9201。 */
class Es8AuditClientIntegrationTest {
    private static final String INDEX = "audit_log_it_es8";
    private static final String TENANT_INDEX = INDEX + "-t1";
    private static final String EVENT_ID = "es8-it-1";
    private static final String FRESH_ID = "es8-it-fresh";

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
        for (String index : new String[]{INDEX, TENANT_INDEX}) {
            try {
                client.indices().delete(d -> d.index(index));
            } catch (Exception ignored) {
                // index does not exist yet
            }
        }
        properties = new EsAuditProperties();
        properties.setUris(Collections.singletonList(uri));
        properties.setIndex(INDEX);
        store = new EsAuditStore(new ElasticsearchJavaEsAuditClient(client), properties);
    }

    @AfterAll
    static void tearDown() throws IOException {
        if (client != null) {
            for (String index : new String[]{INDEX, TENANT_INDEX}) {
                try {
                    client.indices().delete(d -> d.index(index));
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
        if (transport != null) {
            transport.close();
        }
    }

    private static AuditEvent dbEvent() {
        AuditEvent event = new AuditEvent();
        event.setEventId(EVENT_ID);
        event.setTenantId("t1");
        event.setItemId(10L);
        event.setRuleId(20L);
        event.setItemCode("USER_CHANGE");
        event.setRuleCode("user-table-change");
        event.setModule("user");
        event.setTitle("es8-it");
        event.setContent("用户：李四");
        event.setTargetType(AuditEvent.TARGET_TYPE_DB);
        event.setContentSchemaVersion(2);
        event.setStatus(AuditEvent.Status.SUCCESS);
        event.setOperatorId("u-1");
        event.setOperatorName("管理员");
        event.setTraceId("trace-1");
        event.setRequestId("req-1");
        event.setIp("10.0.0.1");
        event.setCostMs(5);
        event.setRuleRevision(7L);
        event.setItemRevision(3L);
        Map<String, Object> keys = new LinkedHashMap<String, Object>();
        keys.put("id", 42L);
        keys.put("user_code", "U001");
        event.setTargetKeyJson(keys);
        Map<String, Object> content = new LinkedHashMap<String, Object>();
        content.put("table", "t_user");
        content.put("operation", "UPDATE");
        Map<String, Object> original = new LinkedHashMap<String, Object>();
        original.put("id", 42L);
        original.put("name", "张三");
        Map<String, Object> update = new LinkedHashMap<String, Object>();
        update.put("name", "李四");
        content.put("original", original);
        content.put("update", update);
        event.setContentJson(content);
        event.setCreatedAt(System.currentTimeMillis() - 200L * 86400000L);
        return event;
    }

    private static AuditEvent methodEvent() {
        AuditEvent event = new AuditEvent();
        event.setEventId(FRESH_ID);
        event.setTenantId("");
        event.setItemId(101L);
        event.setRuleId(201L);
        event.setItemCode("ORDER_FIND");
        event.setRuleCode("order-find");
        event.setModule("order");
        event.setTitle("es8-fresh");
        event.setContent("查询订单");
        event.setTargetType(AuditEvent.TARGET_TYPE_METHOD);
        event.setContentSchemaVersion(1);
        event.setStatus(AuditEvent.Status.SUCCESS);
        Map<String, Object> content = new LinkedHashMap<String, Object>();
        content.put("orderNo", "O1");
        event.setContentJson(content);
        Map<String, Object> keys = new LinkedHashMap<String, Object>();
        keys.put("orderNo", "O1");
        event.setTargetKeyJson(keys);
        event.setCreatedAt(System.currentTimeMillis());
        return event;
    }

    private static void assertDocument(Map<String, Object> source, String title, String targetType,
                                       int schemaVersion) {
        assertEquals(title, source.get("title"));
        assertEquals(targetType, source.get("targetType"));
        assertEquals(Integer.valueOf(schemaVersion), source.get("contentSchemaVersion"));
        assertEquals("SUCCESS", source.get("status"));
        assertNotNull(source.get("createdAt"));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void writesAndComparesEveryFieldAndCleansExpired() throws IOException {
        AuditEvent event = dbEvent();
        AuditEvent fresh = methodEvent();
        store.write(Arrays.asList(event, fresh));
        client.indices().refresh(r -> r.index(INDEX, TENANT_INDEX));

        GetResponse<Map> written = client.get(g -> g.index(TENANT_INDEX).id(EVENT_ID), Map.class);
        assertTrue(written.found());
        Map<String, Object> source = (Map<String, Object>) written.source();
        assertDocument(source, "es8-it", "DB", 2);
        assertEquals(EVENT_ID, source.get("eventId"));
        assertEquals("t1", source.get("tenantId"));
        assertEquals(10, ((Number) source.get("itemId")).intValue());
        assertEquals(20, ((Number) source.get("ruleId")).intValue());
        assertEquals("USER_CHANGE", source.get("itemCode"));
        assertEquals("user-table-change", source.get("ruleCode"));
        assertEquals("user", source.get("module"));
        assertEquals("用户：李四", source.get("content"));
        assertEquals("u-1", source.get("operatorId"));
        assertEquals("管理员", source.get("operatorName"));
        assertEquals("trace-1", source.get("traceId"));
        assertEquals("req-1", source.get("requestId"));
        assertEquals("10.0.0.1", source.get("ip"));
        assertEquals(5, ((Number) source.get("costMs")).intValue());
        assertEquals(7L, ((Number) source.get("ruleRevision")).longValue());
        assertEquals(3L, ((Number) source.get("itemRevision")).longValue());
        Map<?, ?> storedKeys = (Map<?, ?>) source.get("targetKeyJson");
        assertEquals(42L, ((Number) storedKeys.get("id")).longValue());
        assertEquals("U001", storedKeys.get("user_code"));
        Map<?, ?> storedContent = (Map<?, ?>) source.get("contentJson");
        assertEquals("t_user", storedContent.get("table"));
        assertEquals("UPDATE", storedContent.get("operation"));
        assertEquals("张三", ((Map<?, ?>) storedContent.get("original")).get("name"));
        assertEquals("李四", ((Map<?, ?>) storedContent.get("update")).get("name"));

        GetResponse<Map> freshResponse = client.get(g -> g.index(INDEX).id(FRESH_ID), Map.class);
        assertTrue(freshResponse.found());
        Map<String, Object> freshSource = (Map<String, Object>) freshResponse.source();
        assertDocument(freshSource, "es8-fresh", "METHOD", 1);
        assertEquals("", freshSource.get("tenantId"));
        assertEquals("ORDER_FIND", freshSource.get("itemCode"));
        assertEquals("查询订单", freshSource.get("content"));
        assertEquals("O1", ((Map<?, ?>) freshSource.get("targetKeyJson")).get("orderNo"));
        assertEquals("O1", ((Map<?, ?>) freshSource.get("contentJson")).get("orderNo"));

        // targetKeyJson 为 flattened，可按 targetKeyJson.id 检索
        long flattened = client.count(c -> c.index(TENANT_INDEX)
                .query(q -> q.term(t -> t.field("targetKeyJson.id").value("42")))).count();
        assertEquals(1L, flattened);
        long byType = client.count(c -> c.index(INDEX)
                .query(q -> q.term(t -> t.field("targetType").value("METHOD")))).count();
        assertEquals(1L, byType);

        event.setTitle("es8-it-rewrite");
        store.write(Collections.singletonList(event));
        client.indices().refresh(r -> r.index(INDEX, TENANT_INDEX));
        assertEquals("es8-it-rewrite",
                client.get(g -> g.index(TENANT_INDEX).id(EVENT_ID), Map.class).source().get("title"));
        long count = client.count(c -> c.index(TENANT_INDEX)
                .query(q -> q.term(t -> t.field("eventId").value(EVENT_ID)))).count();
        assertEquals(1L, count);

        EsAuditCleaner cleaner = new EsAuditCleaner(new ElasticsearchJavaEsAuditClient(client), properties, 180);
        CleanResult result = cleaner.cleanExpired();
        assertTrue(result.getDeleted() >= 1, "deleted=" + result.getDeleted());

        client.indices().refresh(r -> r.index(INDEX, TENANT_INDEX));
        assertFalse(client.exists(e -> e.index(TENANT_INDEX).id(EVENT_ID)).value());
        assertTrue(client.exists(e -> e.index(INDEX).id(FRESH_ID)).value(), "非过期事件不应被清理");
    }
}
