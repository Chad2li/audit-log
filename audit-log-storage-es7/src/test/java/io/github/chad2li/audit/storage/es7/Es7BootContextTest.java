package io.github.chad2li.audit.storage.es7;

import org.elasticsearch.client.RequestOptions;
import org.elasticsearch.client.RestHighLevelClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 在真实 Boot 自动配置参与下，audit.es.* 必须生效而不是被 Boot 默认客户端覆盖。 */
class Es7BootContextTest {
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
            RestHighLevelClient client = ctx.getBean(RestHighLevelClient.class);
            assertTrue(client.ping(RequestOptions.DEFAULT));
            boolean usesStub = client.getLowLevelClient().getNodes().stream()
                    .anyMatch(node -> node.getHost().getPort() == server.port());
            assertTrue(usesStub, "expected client pointing at stub " + server.baseUrl());
        } finally {
            server.close();
        }
    }
}
