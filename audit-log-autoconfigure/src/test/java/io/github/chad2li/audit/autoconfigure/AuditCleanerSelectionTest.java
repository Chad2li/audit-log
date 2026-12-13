package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.storage.db.JdbcAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class AuditCleanerSelectionTest {
    private static AuditCleaner customCleaner() {
        return new AuditCleaner() {
            @Override public CleanResult cleanExpired() { return new CleanResult(0, 0, false); }
            @Override public CleanResult cleanBefore(long epochMillis, int batchSize) { return new CleanResult(0, 0, false); }
        };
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
    void esClientSelectsEsCleaner() {
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        ctx.registerBean("fakeEsClient", EsAuditClient.class, AuditStoreSelectionTest.FakeEsAuditClient::new);
        ctx.refresh();
        try {
            assertInstanceOf(EsAuditCleaner.class, ctx.getBean(AuditCleaner.class));
        } finally {
            ctx.close();
        }
    }

    @Test
    void userCleanerWinsOverBackendCleaner() {
        AuditCleaner custom = customCleaner();
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        ctx.registerBean("customCleaner", AuditCleaner.class, () -> custom);
        ctx.registerBean("jdbc", JdbcTemplate.class, () -> AuditStoreSelectionTest.h2Jdbc("cleaner_user"));
        ctx.refresh();
        try {
            assertSame(custom, ctx.getBean(AuditCleaner.class));
        } finally {
            ctx.close();
        }
    }

    @Test
    void businessStoreWithoutCleanerHasNoCleanerBean() {
        AuditStore custom = events -> { };
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        ctx.registerBean("customStore", AuditStore.class, () -> custom);
        ctx.refresh();
        try {
            assertNull(ctx.getBeanProvider(AuditCleaner.class).getIfAvailable());
        } finally {
            ctx.close();
        }
    }
}
