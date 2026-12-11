package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.storage.db.JdbcAuditStore;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditDocument;
import io.github.chad2li.audit.storage.es.EsAuditStore;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

class AuditStoreSelectionTest {
    static class FakeEsAuditClient implements EsAuditClient {
        @Override
        public void bulkIndex(String index, List<EsAuditDocument> documents) {
        }

        @Override
        public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) {
            return 0;
        }

        @Override
        public boolean indexExists(String index) {
            return true;
        }

        @Override
        public void createIndex(String index, String createIndexBody) {
        }
    }

    static AnnotationConfigApplicationContext context() {
        Map<String, Object> props = new HashMap<String, Object>();
        props.put("audit.base-packages", "io.github.chad2li.audit.testfixture");
        props.put("audit.async", "false");
        props.put("audit.dead-letter.path", "target/test-dead-letter.log");
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        ctx.register(AuditAutoConfiguration.class);
        return ctx;
    }

    static JdbcTemplate h2Jdbc(String name) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        return new JdbcTemplate(dataSource);
    }

    @Test
    void esClientSelectsEsStore() {
        AnnotationConfigApplicationContext ctx = context();
        ctx.registerBean("fakeEsClient", EsAuditClient.class, FakeEsAuditClient::new);
        ctx.registerBean("jdbc", JdbcTemplate.class, () -> h2Jdbc("store_es_jdbc"));
        ctx.refresh();
        try {
            assertInstanceOf(EsAuditStore.class, ctx.getBean(AuditStore.class));
        } finally {
            ctx.close();
        }
    }

    @Test
    void jdbcOnlySelectsJdbcStore() {
        AnnotationConfigApplicationContext ctx = context();
        ctx.registerBean("jdbc", JdbcTemplate.class, () -> h2Jdbc("store_jdbc"));
        ctx.refresh();
        try {
            assertInstanceOf(JdbcAuditStore.class, ctx.getBean(AuditStore.class));
        } finally {
            ctx.close();
        }
    }

    @Test
    void nothingSelectsNoopStore() {
        AnnotationConfigApplicationContext ctx = context();
        ctx.refresh();
        try {
            AuditStore store = ctx.getBean(AuditStore.class);
            assertFalse(store instanceof EsAuditStore);
            assertFalse(store instanceof JdbcAuditStore);
            store.write(Collections.<AuditEvent>emptyList());
        } finally {
            ctx.close();
        }
    }

    @Test
    void businessStoreWins() {
        AuditStore custom = new AuditStore() {
            @Override
            public void write(List<AuditEvent> events) {
            }
        };
        AnnotationConfigApplicationContext ctx = context();
        ctx.registerBean("customStore", AuditStore.class, () -> custom);
        ctx.registerBean("fakeEsClient", EsAuditClient.class, FakeEsAuditClient::new);
        ctx.refresh();
        try {
            assertSame(custom, ctx.getBean(AuditStore.class));
            assertEquals(1, ctx.getBeanNamesForType(AuditStore.class).length);
        } finally {
            ctx.close();
        }
    }

    @Test
    void esClientTakesPrecedenceOverJdbc() {
        AnnotationConfigApplicationContext ctx = context();
        ctx.registerBean("fakeEsClient", EsAuditClient.class, FakeEsAuditClient::new);
        ctx.registerBean("jdbc", JdbcTemplate.class, () -> h2Jdbc("store_precedence"));
        ctx.refresh();
        try {
            assertInstanceOf(EsAuditStore.class, ctx.getBean(AuditStore.class));
        } finally {
            ctx.close();
        }
    }
}
