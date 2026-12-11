package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.storage.db.JdbcAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

class AuditCleanerSelectionTest {
    @Test
    void esClientSelectsEsCleaner() {
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        ctx.registerBean("fakeEsClient", EsAuditClient.class, AuditStoreSelectionTest.FakeEsAuditClient::new);
        ctx.registerBean("jdbc", JdbcTemplate.class, () -> AuditStoreSelectionTest.h2Jdbc("cleaner_es_jdbc"));
        ctx.refresh();
        try {
            assertInstanceOf(EsAuditCleaner.class, ctx.getBean(AuditCleaner.class));
        } finally {
            ctx.close();
        }
    }

    @Test
    void jdbcOnlySelectsJdbcCleaner() {
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        ctx.registerBean("jdbc", JdbcTemplate.class, () -> AuditStoreSelectionTest.h2Jdbc("cleaner_jdbc"));
        ctx.refresh();
        try {
            assertInstanceOf(JdbcAuditCleaner.class, ctx.getBean(AuditCleaner.class));
        } finally {
            ctx.close();
        }
    }

    @Test
    void businessCleanerWins() {
        AuditCleaner custom = new AuditCleaner() {
            @Override
            public CleanResult cleanExpired() {
                return new CleanResult(0, 0, false);
            }

            @Override
            public CleanResult cleanBefore(long epochMillis, int batchSize) {
                return new CleanResult(0, 0, false);
            }
        };
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        ctx.registerBean("customCleaner", AuditCleaner.class, () -> custom);
        ctx.registerBean("fakeEsClient", EsAuditClient.class, AuditStoreSelectionTest.FakeEsAuditClient::new);
        ctx.refresh();
        try {
            assertSame(custom, ctx.getBean(AuditCleaner.class));
            assertEquals(1, ctx.getBeanNamesForType(AuditCleaner.class).length);
        } finally {
            ctx.close();
        }
    }
}
