package io.github.chad2li.audit.storage.es7;

import io.github.chad2li.audit.storage.es.EsAuditClientException;
import io.github.chad2li.audit.storage.es.EsAuditDocument;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestHighLevelClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestHighLevelEsAuditClientTest {
    private StubEsServer server;
    private RestHighLevelClient restClient;
    private RestHighLevelEsAuditClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new StubEsServer();
        restClient = new RestHighLevelClient(RestClient.builder(HttpHost.create(server.baseUrl())));
        client = new RestHighLevelEsAuditClient(restClient);
    }

    @AfterEach
    void tearDown() throws IOException {
        restClient.close();
        server.close();
    }

    private static EsAuditDocument document() {
        Map<String, Object> source = new LinkedHashMap<String, Object>();
        source.put("eventId", "e1");
        source.put("tenantId", "t1");
        return new EsAuditDocument("e1", source);
    }

    @Test
    void bulkSendsIndexActionWithIdAndSource() {
        client.bulkIndex("audit_log", Collections.singletonList(document()));

        String body = server.lastBody("/_bulk");
        assertTrue(body.contains("\"index\""), body);
        assertTrue(body.contains("\"_index\":\"audit_log\""), body);
        assertTrue(body.contains("\"_id\":\"e1\""), body);
        assertTrue(body.contains("\"eventId\":\"e1\""), body);
    }

    @Test
    void bulkItemErrorThrows() {
        server.bulkResponse = "{\"errors\":true,\"items\":[{\"index\":{\"_index\":\"audit_log\","
                + "\"_id\":\"e1\",\"status\":400,\"error\":{\"type\":\"mapper_parsing_exception\","
                + "\"reason\":\"bad doc\"}}}]}";

        EsAuditClientException e = assertThrows(EsAuditClientException.class,
                () -> client.bulkIndex("audit_log", Collections.singletonList(document())));
        assertTrue(e.getMessage().contains("bad doc"), e.getMessage());
    }

    @Test
    void deleteByQueryReturnsDeleted() {
        server.deleted = 7L;

        long deleted = client.deleteByCreatedAtBefore("audit_log", 1000L, 5);

        assertEquals(7L, deleted);
        String body = server.lastBody("/audit_log/_delete_by_query");
        assertTrue(body.contains("createdAt"), body);
        assertTrue(body.contains("1000"), body);
    }

    @Test
    void indexExistsUsesHead() {
        server.indexHeadStatus = 200;
        assertTrue(client.indexExists("audit_log"));

        server.indexHeadStatus = 404;
        assertFalse(client.indexExists("audit_log"));
    }

    @Test
    void createIndexSendsMappingBody() {
        client.createIndex("audit_log", "{\"mappings\":{\"properties\":{\"module\":{\"type\":\"keyword\"}}}}");

        String body = server.lastBody("/audit_log");
        assertTrue(body.contains("\"mappings\""), body);
        assertTrue(body.contains("\"module\""), body);
    }

    @Test
    void createIndexAlreadyExistsIsSuccess() {
        server.createIndexStatus = 400;
        server.createIndexResponse = "{\"error\":{\"root_cause\":[{\"type\":\"resource_already_exists_exception\","
                + "\"reason\":\"index [audit_log] already exists\"}],"
                + "\"type\":\"resource_already_exists_exception\","
                + "\"reason\":\"index [audit_log] already exists\"},\"status\":400}";

        client.createIndex("audit_log", "{\"mappings\":{}}");
    }

    @Test
    void bulkEncodesSourceFields() {
        List<EsAuditDocument> documents = new ArrayList<EsAuditDocument>();
        documents.add(document());
        client.bulkIndex("audit_log", documents);

        String body = server.lastBody("/_bulk");
        assertTrue(body.contains("\"tenantId\":\"t1\""), body);
    }

    @Test
    void bulkServerErrorIsWrapped() {
        server.bulkStatus = 500;

        EsAuditClientException e = assertThrows(EsAuditClientException.class,
                () -> client.bulkIndex("audit_log", Collections.singletonList(document())));
        assertTrue(e.getMessage().contains("bulk index failed"), e.getMessage());
    }

    @Test
    void deleteServerErrorIsWrapped() {
        server.deleteStatus = 500;

        EsAuditClientException e = assertThrows(EsAuditClientException.class,
                () -> client.deleteByCreatedAtBefore("audit_log", 1000L, 5));
        assertTrue(e.getMessage().contains("delete by query failed"), e.getMessage());
    }

    @Test
    void indexExistsServerErrorIsWrapped() {
        server.indexHeadStatus = 500;

        EsAuditClientException e = assertThrows(EsAuditClientException.class,
                () -> client.indexExists("audit_log"));
        assertTrue(e.getMessage().contains("check index existence failed"), e.getMessage());
    }
    @Test
    void deleteDetailedReportsVersionConflicts() {
        server.deleted = 3L;
        server.versionConflicts = 2L;

        io.github.chad2li.audit.storage.es.EsDeleteResult result =
                client.deleteByCreatedAtBeforeDetailed("audit_log", 1000L, 5);

        assertEquals(3L, result.getDeleted());
        assertEquals(2L, result.getVersionConflicts());
    }

    @Test
    void deleteTimeoutIsWrapped() {
        server.timedOut = true;

        EsAuditClientException e = assertThrows(EsAuditClientException.class,
                () -> client.deleteByCreatedAtBeforeDetailed("audit_log", 1000L, 5));
        assertTrue(e.getMessage().contains("timed out"), e.getMessage());
    }

    @Test
    void deleteFailuresAreWrapped() {
        server.deleteFailures = "[{\"index\":\"audit_log\",\"id\":\"1\",\"status\":409,\"cause\":{\"type\":\"version_conflict_engine_exception\",\"reason\":\"delete boom\"}}]";

        EsAuditClientException e = assertThrows(EsAuditClientException.class,
                () -> client.deleteByCreatedAtBeforeDetailed("audit_log", 1000L, 5));
        assertTrue(e.getMessage().contains("failures"), e.getMessage());
    }

}
