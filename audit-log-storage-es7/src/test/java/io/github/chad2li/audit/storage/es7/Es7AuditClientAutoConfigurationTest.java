package io.github.chad2li.audit.storage.es7;

import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestHighLevelClient;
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

class Es7AuditClientAutoConfigurationTest {
    private StubEsServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = new StubEsServer();
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private AnnotationConfigApplicationContext context(Class<?>... configs) {
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                "test", Collections.<String, Object>singletonMap("audit.es.uris", server.baseUrl())));
        ctx.register(configs);
        ctx.refresh();
        return ctx;
    }

    @Test
    void createsRestHighLevelClientAndEsAuditClient() throws IOException {
        AnnotationConfigApplicationContext ctx = context(Es7AuditClientAutoConfiguration.class);
        try {
            assertNotNull(ctx.getBean(EsAuditProperties.class));
            assertNotNull(ctx.getBean(RestHighLevelClient.class));
            EsAuditClient esClient = ctx.getBean(EsAuditClient.class);
            assertEquals(RestHighLevelEsAuditClient.class, esClient.getClass());
            assertTrue(ctx.getBean(RestHighLevelClient.class).ping(RequestOptions.DEFAULT));
        } finally {
            ctx.close();
        }
    }

    @Test
    void reusesHostRestHighLevelClient() {
        RestHighLevelClient host = new RestHighLevelClient(RestClient.builder(HttpHost.create(server.baseUrl())));
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                "test", Collections.<String, Object>singletonMap("audit.es.uris", server.baseUrl())));
        ctx.registerBean("hostClient", RestHighLevelClient.class, () -> host,
                bd -> bd.setDestroyMethodName(""));
        ctx.register(Es7AuditClientAutoConfiguration.class);
        ctx.refresh();
        try {
            assertEquals(1, ctx.getBeanNamesForType(RestHighLevelClient.class).length);
            assertSame(host, ctx.getBean(RestHighLevelClient.class));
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
    void hostClientSurvivesContextClose() throws IOException {
        RestHighLevelClient host = new RestHighLevelClient(RestClient.builder(HttpHost.create(server.baseUrl())));
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                "test", Collections.<String, Object>singletonMap("audit.es.uris", server.baseUrl())));
        ctx.registerBean("hostClient", RestHighLevelClient.class, () -> host,
                bd -> bd.setDestroyMethodName(""));
        ctx.register(Es7AuditClientAutoConfiguration.class);
        ctx.refresh();
        ctx.close();

        assertTrue(host.ping(RequestOptions.DEFAULT));
        host.close();
    }

    @Test
    void moduleCreatedClientIsClosedWithContext() throws IOException {
        AnnotationConfigApplicationContext ctx = context(Es7AuditClientAutoConfiguration.class);
        RestHighLevelClient created = ctx.getBean(RestHighLevelClient.class);
        assertTrue(created.ping(RequestOptions.DEFAULT));

        ctx.close();

        assertThrows(Exception.class, () -> created.ping(RequestOptions.DEFAULT));
    }
}
