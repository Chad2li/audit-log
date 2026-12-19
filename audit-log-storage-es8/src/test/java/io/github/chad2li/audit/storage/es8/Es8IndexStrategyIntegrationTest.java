package io.github.chad2li.audit.storage.es8;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.CleanResult;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.GetResponse;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import io.github.chad2li.audit.storage.es.EsAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import io.github.chad2li.audit.storage.es.EsAuditStore;
import io.github.chad2li.audit.storage.es.EsIndexNameStrategy;
import io.github.chad2li.audit.storage.es.TemplateEsIndexNameStrategy;
import org.apache.http.util.EntityUtils;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.ResponseException;
import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 需要真实 ES 8：-Daudit.test.es.uri=http://127.0.0.1:9201。 */
class Es8IndexStrategyIntegrationTest {
    private static final String PREFIX = "audit_log_it_es8s";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Pattern COUNT = Pattern.compile("\"count\"\\s*:\\s*(\\d+)");

    private static RestClientTransport transport;
    private static ElasticsearchClient client;
    private static RestClient rest;
    private static final List<String> bases = new ArrayList<String>();

    @BeforeAll
    static void setUp() throws Exception {
        String uri = System.getProperty("audit.test.es.uri");
        Assumptions.assumeTrue(uri != null && !uri.trim().isEmpty(), "audit.test.es.uri not set");
        rest = RestClient.builder(org.apache.http.HttpHost.create(uri)).build();
        transport = new RestClientTransport(rest, new JacksonJsonpMapper());
        client = new ElasticsearchClient(transport);
        try {
            Assumptions.assumeTrue(client.ping().value(), "elasticsearch not reachable at " + uri);
        } catch (Exception e) {
            Assumptions.assumeTrue(false, "elasticsearch not reachable at " + uri + ": " + e);
        }
        bases.addAll(Arrays.asList(PREFIX + "a", PREFIX + "pre", PREFIX + "off", PREFIX + "noilm"));
        cleanupAll();
    }

    @AfterAll
    static void tearDown() throws IOException {
        if (transport != null) {
            cleanupAll();
            transport.close();
        }
    }

    private static void cleanupAll() {
        Pattern indexName = Pattern.compile("\"index\"\\s*:\\s*\"([^\"]+)\"");
        for (String base : bases) {
            try {
                String body = http("GET", "/_cat/indices/" + base + "*?format=json&h=index", null);
                Matcher matcher = indexName.matcher(body);
                while (matcher.find()) {
                    deleteIgnore("DELETE", "/" + matcher.group(1), null);
                }
            } catch (Exception ignored) {
                // no matching indices
            }
            deleteIgnore("DELETE", "/_index_template/" + base + "-template", null);
            deleteIgnore("DELETE", "/_ilm/policy/" + base + "-policy", null);
        }
    }

    private static String http(String method, String path, String body) throws IOException {
        Request request = new Request(method, path);
        if (body != null) {
            request.setJsonEntity(body);
        }
        Response response = rest.performRequest(request);
        return response.getEntity() == null ? ""
                : EntityUtils.toString(response.getEntity(), "UTF-8");
    }

    private static int status(String method, String path) throws IOException {
        Request request = new Request(method, path);
        try {
            return rest.performRequest(request).getStatusLine().getStatusCode();
        } catch (ResponseException e) {
            return e.getResponse().getStatusLine().getStatusCode();
        }
    }

    private static void deleteIgnore(String method, String path, String body) {
        try {
            http(method, path, body);
        } catch (Exception ignored) {
            // resource absent
        }
    }

    private static String dateStr(LocalDate date) {
        return date.format(DATE);
    }

    private static long epoch(LocalDate date) {
        return date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static EsAuditProperties dynamicProps(String base, boolean autoCreate) {
        EsAuditProperties p = new EsAuditProperties();
        p.setIndex(base + "-{yyyyMMdd}");
        p.setAutoCreateIndex(autoCreate);
        return p;
    }

    private static AuditEvent event(String id, String tenant, String title, LocalDate date) {
        AuditEvent event = new AuditEvent();
        event.setEventId(id);
        event.setTenantId(tenant);
        event.setItemId(10L);
        event.setRuleId(20L);
        event.setItemCode("USER_CHANGE");
        event.setRuleCode("user-table-change");
        event.setModule("user");
        event.setTitle(title);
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
        event.setCreatedAt(epoch(date));
        return event;
    }

    private static int count(String endpoint) throws IOException {
        String body = http("GET", endpoint, null);
        Matcher matcher = COUNT.matcher(body);
        assertTrue(matcher.find(), body);
        return Integer.parseInt(matcher.group(1));
    }

    private static void refresh(String... indices) throws IOException {
        for (String index : indices) {
            http("POST", "/" + index + "/_refresh", null);
        }
    }

    private static Map<String, Object> getSource(String index, String id) throws IOException {
        GetResponse<Map> response = client.get(g -> g.index(index).id(id), Map.class);
        assertTrue(response.found(), "missing doc " + id + " in " + index);
        @SuppressWarnings("unchecked")
        Map<String, Object> source = (Map<String, Object>) response.source();
        return source;
    }

    @Test
    @SuppressWarnings("unchecked")
    void dynamicIndexTemplateAliasIlmAndTenantIsolation() throws Exception {
        String base = PREFIX + "a";
        LocalDate today = LocalDate.now();
        LocalDate old = today.minusDays(200);
        String t1Now = base + "-t1-" + dateStr(today);
        String t1Old = base + "-t1-" + dateStr(old);
        String t2Now = base + "-t2-" + dateStr(today);
        String noneNow = base + "-" + dateStr(today);

        EsAuditProperties props = dynamicProps(base, true);
        EsIndexNameStrategy strategy = new TemplateEsIndexNameStrategy(props);
        EsAuditStore store = new EsAuditStore(new ElasticsearchJavaEsAuditClient(client, rest), props, strategy, 30);

        store.write(Arrays.asList(
                event("t1-now", "t1", "t1-now-title", today),
                event("t1-old", "t1", "t1-old-title", old),
                event("t2-now", "t2", "t2-now-title", today),
                event("none-now", "", "none-now-title", today)));
        refresh(t1Now, t1Old, t2Now, noneNow);

        String template = http("GET", "/_index_template/" + base + "-template", null);
        assertTrue(template.contains(base + "-*"), template);
        assertTrue(template.contains(base + "-policy"), template);
        assertTrue(template.contains("createdAt"), template);
        assertTrue(template.contains("targetKeyJson"), template);
        assertFalse(template.contains("\"aliases\""), template);

        String policy = http("GET", "/_ilm/policy/" + base + "-policy", null);
        assertTrue(policy.contains("30d"), policy);
        assertTrue(policy.contains("delete"), policy);

        for (String index : Arrays.asList(t1Now, t1Old, t2Now, noneNow)) {
            String settings = http("GET", "/" + index + "/_settings", null);
            assertTrue(settings.contains("\"lifecycle\""), settings);
            assertTrue(settings.contains(base + "-policy"), settings);
            String mapping = http("GET", "/" + index + "/_mapping", null);
            assertTrue(mapping.contains("createdAt"), mapping);
            assertTrue(mapping.contains("targetKeyJson"), mapping);
            assertTrue(mapping.contains("flattened"), mapping);
        }

        assertEquals(2, count("/" + base + "--t1/_count"));
        assertEquals(1, count("/" + base + "--t2/_count"));
        assertEquals(1, count("/" + base + "--/_count"));
        assertEquals(4, count("/" + base + "-*/_count"));
        assertFalse(http("GET", "/" + base + "--t1/_search", null).contains("\"t2-now\""));

        // 逐字段比对文档
        Map<String, Object> doc = getSource(t1Now, "t1-now");
        assertEquals("t1-now", doc.get("eventId"));
        assertEquals("t1", doc.get("tenantId"));
        assertEquals("t1-now-title", doc.get("title"));
        assertEquals("DB", doc.get("targetType"));
        assertEquals(10, ((Number) doc.get("itemId")).intValue());
        assertEquals(20, ((Number) doc.get("ruleId")).intValue());
        assertEquals("USER_CHANGE", doc.get("itemCode"));
        assertEquals("user-table-change", doc.get("ruleCode"));
        assertEquals("user", doc.get("module"));
        assertEquals("用户：李四", doc.get("content"));
        assertEquals(Integer.valueOf(2), doc.get("contentSchemaVersion"));
        assertEquals("SUCCESS", doc.get("status"));
        assertEquals("u-1", doc.get("operatorId"));
        assertEquals("管理员", doc.get("operatorName"));
        assertEquals("trace-1", doc.get("traceId"));
        assertEquals("req-1", doc.get("requestId"));
        assertEquals("10.0.0.1", doc.get("ip"));
        assertEquals(5, ((Number) doc.get("costMs")).intValue());
        assertEquals(7L, ((Number) doc.get("ruleRevision")).longValue());
        assertEquals(3L, ((Number) doc.get("itemRevision")).longValue());
        assertEquals(epoch(today), ((Number) doc.get("createdAt")).longValue());
        assertEquals(42L, ((Number) ((Map<?, ?>) doc.get("targetKeyJson")).get("id")).longValue());
        assertEquals("U001", ((Map<?, ?>) doc.get("targetKeyJson")).get("user_code"));
        Map<?, ?> content = (Map<?, ?>) doc.get("contentJson");
        assertEquals("t_user", content.get("table"));
        assertEquals("UPDATE", content.get("operation"));
        assertEquals("张三", ((Map<?, ?>) content.get("original")).get("name"));
        assertEquals("李四", ((Map<?, ?>) content.get("update")).get("name"));

        Map<String, Object> t2Doc = getSource(t2Now, "t2-now");
        assertEquals("t2", t2Doc.get("tenantId"));
        assertEquals("t2-now-title", t2Doc.get("title"));
        Map<String, Object> noneDoc = getSource(noneNow, "none-now");
        assertEquals("", noneDoc.get("tenantId"));
        assertEquals("none-now-title", noneDoc.get("title"));
        assertEquals("t1-old-title", getSource(t1Old, "t1-old").get("title"));

        // ILM 托管时清理器 no-op
        EsAuditCleaner cleaner = new EsAuditCleaner(new ElasticsearchJavaEsAuditClient(client, rest), props, 30, strategy);
        CleanResult cleanResult = cleaner.cleanBefore(System.currentTimeMillis(), 10);
        assertEquals(0, cleanResult.getDeleted());
        assertEquals(0, cleanResult.getBatches());
        refresh(t1Old);
        assertTrue(getSource(t1Old, "t1-old").get("title") != null);
    }

    @Test
    void preExistingIndexGetsIlmAndAlias() throws Exception {
        String base = PREFIX + "pre";
        LocalDate today = LocalDate.now();
        String index = base + "-t3-" + dateStr(today);
        http("PUT", "/" + index, "{}");

        EsAuditProperties props = dynamicProps(base, true);
        EsIndexNameStrategy strategy = new TemplateEsIndexNameStrategy(props);
        EsAuditStore store = new EsAuditStore(new ElasticsearchJavaEsAuditClient(client, rest), props, strategy, 30);
        store.write(Collections.singletonList(event("pre-1", "t3", "pre-title", today)));
        refresh(index);

        String settings = http("GET", "/" + index + "/_settings", null);
        assertTrue(settings.contains("\"lifecycle\""), settings);
        assertTrue(settings.contains(base + "-policy"), settings);
        assertEquals(1, count("/" + base + "--t3/_count"));
        assertEquals("pre-title", getSource(index, "pre-1").get("title"));
    }

    @Test
    void autoCreateFalseWritesWithoutInfrastructure() throws Exception {
        String base = PREFIX + "off";
        LocalDate today = LocalDate.now();
        String index = base + "-t1-" + dateStr(today);
        http("PUT", "/" + index, "{}");

        EsAuditProperties props = dynamicProps(base, false);
        EsIndexNameStrategy strategy = new TemplateEsIndexNameStrategy(props);
        EsAuditStore store = new EsAuditStore(new ElasticsearchJavaEsAuditClient(client, rest), props, strategy, 30);
        store.write(Collections.singletonList(event("off-1", "t1", "off-title", today)));
        refresh(index);

        assertEquals("off-title", getSource(index, "off-1").get("title"));
        assertEquals(404, status("GET", "/_index_template/" + base + "-template"));
        assertEquals(404, status("GET", "/_ilm/policy/" + base + "-policy"));
        assertEquals(404, status("GET", "/" + base + "--t1/_count"));
    }

    @Test
    void dynamicCleanerWithoutIlmDeletesExpiredAcrossIndices() throws Exception {
        String base = PREFIX + "noilm";
        LocalDate today = LocalDate.now();
        LocalDate old = today.minusDays(200);
        String oldIndex = base + "-t1-" + dateStr(old);
        String freshIndex = base + "-t1-" + dateStr(today);

        EsAuditProperties props = dynamicProps(base, true);
        props.getIlm().setEnabled(false);
        EsIndexNameStrategy strategy = new TemplateEsIndexNameStrategy(props);
        ElasticsearchJavaEsAuditClient auditClient = new ElasticsearchJavaEsAuditClient(client, rest);
        EsAuditStore store = new EsAuditStore(auditClient, props, strategy, 180);
        store.write(Arrays.asList(
                event("old-1", "t1", "old-title", old),
                event("fresh-1", "t1", "fresh-title", today)));
        refresh(oldIndex, freshIndex);

        assertEquals(404, status("GET", "/_ilm/policy/" + base + "-policy"));
        assertEquals(2, count("/" + base + "--t1/_count")); // 别名有效

        EsAuditCleaner cleaner = new EsAuditCleaner(auditClient, props, 180, strategy);
        CleanResult result = cleaner.cleanExpired();
        assertTrue(result.getDeleted() >= 1, "deleted=" + result.getDeleted());
        refresh(oldIndex, freshIndex);

        assertTrue(status("HEAD", "/" + oldIndex + "/_doc/old-1") == 404);
        assertEquals("fresh-title", getSource(freshIndex, "fresh-1").get("title"));
        assertEquals(1, count("/" + base + "--t1/_count"));
    }
}
