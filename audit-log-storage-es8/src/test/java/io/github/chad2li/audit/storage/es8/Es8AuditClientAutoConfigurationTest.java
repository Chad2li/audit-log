package io.github.chad2li.audit.storage.es8;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.Endpoint;
import co.elastic.clients.transport.TransportOptions;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import org.apache.http.HttpHost;
import org.elasticsearch.client.Request;
import org.elasticsearch.client.Response;
import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Es8AuditClientAutoConfigurationTest {
    private StubEsServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = new StubEsServer();
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private AnnotationConfigApplicationContext newContext() {
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                "test", Collections.<String, Object>singletonMap("audit.es.uris", server.baseUrl())));
        return ctx;
    }

    private RestClient hostRestClient() {
        return RestClient.builder(HttpHost.create(server.baseUrl())).build();
    }

    @Test
    void createsRestClientElasticsearchClientAndEsAuditClient() throws IOException {
        AnnotationConfigApplicationContext ctx = newContext();
        ctx.register(Es8AuditClientAutoConfiguration.class);
        ctx.refresh();
        try {
            assertNotNull(ctx.getBean(EsAuditProperties.class));
            assertNotNull(ctx.getBean(RestClient.class));
            assertNotNull(ctx.getBean(ElasticsearchClient.class));
            assertEquals(ElasticsearchJavaEsAuditClient.class, ctx.getBean(EsAuditClient.class).getClass());
            assertTrue(ctx.getBean(ElasticsearchClient.class).info().version().number().startsWith("8."));
        } finally {
            ctx.close();
        }
    }

    @Test
    void reusesHostElasticsearchClient() throws IOException {
        RestClient restClient = hostRestClient();
        RestClientTransport transport = new RestClientTransport(restClient, new JacksonJsonpMapper());
        ElasticsearchClient host = new ElasticsearchClient(transport);
        AnnotationConfigApplicationContext ctx = newContext();
        ctx.registerBean("hostElasticsearchClient", ElasticsearchClient.class, () -> host,
                bd -> bd.setDestroyMethodName(""));
        ctx.register(Es8AuditClientAutoConfiguration.class);
        ctx.refresh();
        try {
            assertEquals(1, ctx.getBeanNamesForType(ElasticsearchClient.class).length);
            assertSame(host, ctx.getBean(ElasticsearchClient.class));
            assertEquals(0, ctx.getBeanNamesForType(RestClient.class).length);
            assertNotNull(ctx.getBean(EsAuditClient.class));
        } finally {
            ctx.close();
            transport.close();
        }
    }

    @Test
    void wrapsHostRestClient() {
        RestClient host = hostRestClient();
        AnnotationConfigApplicationContext ctx = newContext();
        ctx.registerBean("hostRestClient", RestClient.class, () -> host,
                bd -> bd.setDestroyMethodName(""));
        ctx.register(Es8AuditClientAutoConfiguration.class);
        ctx.refresh();
        try {
            assertEquals(1, ctx.getBeanNamesForType(RestClient.class).length);
            assertSame(host, ctx.getBean(RestClient.class));
            assertNotNull(ctx.getBean(ElasticsearchClient.class));
            assertNotNull(ctx.getBean(EsAuditClient.class));
        } finally {
            ctx.close();
            try {
                host.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    @Test
    void hostRestClientSurvivesContextClose() throws IOException {
        RestClient host = hostRestClient();
        AnnotationConfigApplicationContext ctx = newContext();
        ctx.registerBean("hostRestClient", RestClient.class, () -> host,
                bd -> bd.setDestroyMethodName(""));
        ctx.register(Es8AuditClientAutoConfiguration.class);
        ctx.refresh();
        ctx.close();

        Response response = host.performRequest(new Request("GET", "/"));
        assertEquals(200, response.getStatusLine().getStatusCode());
        host.close();
    }

    @Test
    void hostElasticsearchClientSurvivesContextClose() throws IOException {
        RestClient restClient = hostRestClient();
        RestClientTransport transport = new RestClientTransport(restClient, new JacksonJsonpMapper());
        ElasticsearchClient host = new ElasticsearchClient(transport);
        AnnotationConfigApplicationContext ctx = newContext();
        ctx.registerBean("hostElasticsearchClient", ElasticsearchClient.class, () -> host,
                bd -> bd.setDestroyMethodName(""));
        ctx.register(Es8AuditClientAutoConfiguration.class);
        ctx.refresh();
        ctx.close();

        assertTrue(host.info().version().number().startsWith("8."));
        transport.close();
    }

    private static ElasticsearchClient nonRestClient() {
        ElasticsearchTransport transport = new ElasticsearchTransport() {
            @Override
            public <RequestT, ResponseT, ErrorT> ResponseT performRequest(
                    RequestT request, Endpoint<RequestT, ResponseT, ErrorT> endpoint,
                    TransportOptions options) {
                throw new UnsupportedOperationException("not used");
            }

            @Override
            public <RequestT, ResponseT, ErrorT> java.util.concurrent.CompletableFuture<ResponseT> performRequestAsync(
                    RequestT request, Endpoint<RequestT, ResponseT, ErrorT> endpoint,
                    TransportOptions options) {
                throw new UnsupportedOperationException("not used");
            }

            @Override
            public JsonpMapper jsonpMapper() {
                return new JacksonJsonpMapper();
            }

            @Override
            public TransportOptions options() {
                return null;
            }

            @Override
            public void close() {
            }
        };
        return new ElasticsearchClient(transport);
    }

    @Test
    void nonRestClientWithoutRestClientBeanFailsFast() {
        ElasticsearchClient host = nonRestClient();
        AnnotationConfigApplicationContext ctx = newContext();
        ctx.registerBean("hostElasticsearchClient", ElasticsearchClient.class, () -> host,
                bd -> bd.setDestroyMethodName(""));
        ctx.register(Es8AuditClientAutoConfiguration.class);
        try {
            RuntimeException e = assertThrows(RuntimeException.class, ctx::refresh);
            assertTrue(e.getMessage().contains("RestClient"), e.getMessage());
        } finally {
            try {
                ctx.close();
            } catch (RuntimeException ignored) {
                // 刷新失败可能已关闭部分上下文
            }
        }
    }

    @Test
    void nonRestClientFallsBackToRestClientBean() {
        ElasticsearchClient host = nonRestClient();
        RestClient restClient = hostRestClient();
        AnnotationConfigApplicationContext ctx = newContext();
        ctx.registerBean("hostElasticsearchClient", ElasticsearchClient.class, () -> host,
                bd -> bd.setDestroyMethodName(""));
        ctx.registerBean("hostRestClient", RestClient.class, () -> restClient,
                bd -> bd.setDestroyMethodName(""));
        ctx.register(Es8AuditClientAutoConfiguration.class);
        ctx.refresh();
        try {
            EsAuditClient auditClient = ctx.getBean(EsAuditClient.class);
            auditClient.putAlias("abc-20261219", "abc--");
            assertEquals(1, server.requestCount("/abc-20261219/_alias/abc--"));
        } finally {
            ctx.close();
            try {
                restClient.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    @Test
    void moduleCreatedRestClientIsClosedWithContext() {
        AnnotationConfigApplicationContext ctx = newContext();
        ctx.register(Es8AuditClientAutoConfiguration.class);
        ctx.refresh();
        RestClient created = ctx.getBean(RestClient.class);

        ctx.close();

        assertThrows(Exception.class, () -> created.performRequest(new Request("GET", "/")));
    }
}
