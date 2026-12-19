package io.github.chad2li.audit.storage.es8;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** 测试用的极简 ES HTTP 桩。 */
final class StubEsServer implements AutoCloseable {
    private final HttpServer server;
    private final List<String> paths = new CopyOnWriteArrayList<String>();
    private final Map<String, String> lastBodies = new ConcurrentHashMap<String, String>();

    volatile String bulkResponse = "{\"took\":1,\"errors\":false,\"items\":[]}";
    volatile int bulkStatus = 200;
    volatile int deleteStatus = 200;
    volatile int indexHeadStatus = 200;
    volatile int createIndexStatus = 200;
    volatile String createIndexResponse = "{\"acknowledged\":true,\"shards_acknowledged\":true,"
            + "\"index\":\"audit_log\"}";
    volatile long deleted = 0L;
    volatile long versionConflicts = 0L;
    volatile boolean timedOut = false;
    volatile String deleteFailures = "[]";
    volatile boolean ilmExists = false;
    volatile int adminStatus = 200;
    volatile String adminResponse = "{\"acknowledged\":true}";
    volatile int listStatus = 200;
    volatile String listResponse = "[]";

    StubEsServer() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                dispatch(exchange);
            }
        });
        this.server.start();
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        paths.add(path);
        byte[] body = readAll(exchange.getRequestBody());
        if (body.length > 0) {
            lastBodies.put(path, new String(body, StandardCharsets.UTF_8));
        }
        if ("GET".equals(method) && "/".equals(path)) {
            send(exchange, 200, "{\"name\":\"stub\",\"cluster_name\":\"stub\",\"cluster_uuid\":\"stub\","
                    + "\"version\":{\"number\":\"8.19.26\",\"build_flavor\":\"default\",\"build_type\":\"tar\","
                    + "\"build_hash\":\"abc\",\"build_date\":\"2022-01-01T00:00:00.000Z\",\"build_snapshot\":false,"
                    + "\"lucene_version\":\"9.3.0\",\"minimum_wire_compatibility_version\":\"7.17.0\","
                    + "\"minimum_index_compatibility_version\":\"7.0.0\"},"
                    + "\"tagline\":\"You Know, for Search\"}");
        } else if ("POST".equals(method) && "/_bulk".equals(path)) {
            send(exchange, bulkStatus, bulkStatus == 200 ? bulkResponse : errorBody("bulk boom", bulkStatus));
        } else if ("POST".equals(method) && path.endsWith("/_delete_by_query")) {
            if (deleteStatus != 200) {
                send(exchange, deleteStatus, errorBody("delete boom", deleteStatus));
                return;
            }
            send(exchange, 200, "{\"took\":1,\"timed_out\":" + timedOut + ",\"total\":" + deleted
                    + ",\"deleted\":" + deleted + ",\"batches\":1,\"version_conflicts\":" + versionConflicts
                    + ",\"noops\":0,\"retries\":{\"bulk\":0,\"search\":0},\"throttled_millis\":0,"
                    + "\"requests_per_second\":-1.0,\"throttled_until_millis\":0,\"failures\":"
                    + deleteFailures + "}");
        } else if ("GET".equals(method) && path.startsWith("/_cat/indices/")) {
            send(exchange, listStatus, listStatus == 200 ? listResponse : errorBody("list boom", listStatus));
        } else if ("GET".equals(method) && path.startsWith("/_ilm/policy/")) {
            if (ilmExists) {
                send(exchange, 200, "{\"policy\":{}}");
            } else {
                send(exchange, 404, errorBody("policy not found", 404));
            }
        } else if ("HEAD".equals(method)) {
            exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
            exchange.sendResponseHeaders(indexHeadStatus, -1);
            exchange.close();
        } else if ("PUT".equals(method)) {
            boolean admin = path.startsWith("/_index_template/") || path.startsWith("/_ilm/policy/")
                    || path.contains("/_alias/") || path.endsWith("/_settings");
            if (admin) {
                send(exchange, adminStatus, adminStatus == 200 ? adminResponse : errorBody("admin boom", adminStatus));
            } else {
                send(exchange, createIndexStatus, createIndexResponse);
            }
        } else {
            send(exchange, 404, "{\"error\":\"not found\",\"status\":404}");
        }
    }

    private static String errorBody(String reason, int status) {
        return "{\"error\":{\"type\":\"internal_server_error\",\"reason\":\"" + reason + "\"},\"status\":" + status + "}";
    }

    private static void send(HttpExchange exchange, int status, String json) throws IOException {
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("X-Elastic-Product", "Elasticsearch");
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, payload.length);
        OutputStream out = exchange.getResponseBody();
        out.write(payload);
        out.close();
        exchange.close();
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + port();
    }

    int port() {
        return server.getAddress().getPort();
    }

    String lastBody(String path) {
        return lastBodies.get(path);
    }

    int requestCount(String path) {
        int count = 0;
        for (String p : paths) {
            if (p.equals(path)) {
                count++;
            }
        }
        return count;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
