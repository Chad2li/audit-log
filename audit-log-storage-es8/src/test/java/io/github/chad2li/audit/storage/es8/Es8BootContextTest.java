package io.github.chad2li.audit.storage.es8;

import org.elasticsearch.client.Request;
import org.elasticsearch.client.RestClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 在真实 Boot 自动配置参与下，audit.es.* 必须生效而不是被 Boot 默认客户端覆盖。 */
class Es8BootContextTest {
    @Configuration
    @EnableAutoConfiguration
    static class BootApp {
    }

    @Test
    void auditEsUrisWinOverBootDefaults() throws IOException {
        StubEsServer server = new StubEsServer();
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(BootApp.class)
                .web(WebApplicationType.NONE)
                .properties("audit.es.uris=" + server.baseUrl(),
                        "spring.main.banner-mode=off",
                        "logging.level.root=WARN")
                .run()) {
            RestClient client = ctx.getBean(RestClient.class);
            boolean usesStub = client.getNodes().stream()
                    .anyMatch(node -> node.getHost().getPort() == server.port());
            assertTrue(usesStub, "expected client pointing at stub " + server.baseUrl());
            assertEquals(200, client.performRequest(new Request("GET", "/")).getStatusLine().getStatusCode());
        } finally {
            server.close();
        }
    }
}
