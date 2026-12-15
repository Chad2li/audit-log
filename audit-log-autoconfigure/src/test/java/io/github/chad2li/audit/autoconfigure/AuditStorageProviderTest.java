package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.AuditStorageProvider;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.core.spi.CleanResult;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.NestedExceptionUtils;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditStorageProviderTest {
    private static final AuditStore STORE = events -> { };
    private static final AuditCleaner CLEANER = new AuditCleaner() {
        @Override public CleanResult cleanExpired() { return new CleanResult(0, 0, false); }
        @Override public CleanResult cleanBefore(long epochMillis, int batchSize) {
            return new CleanResult(0, 0, false);
        }
    };

    private static AuditStorageProvider provider(final String id) {
        return new AuditStorageProvider() {
            @Override public String id() { return id; }
            @Override public AuditStore store() { return STORE; }
            @Override public AuditCleaner cleaner() { return CLEANER; }
            @Override public String unavailableReason() { return null; }
        };
    }

    @Test
    void customProviderStoreAndCleanerAreBoundById() {
        AuditStoreSelectionTest.runner("io.github.chad2li.audit.storage.db",
                        "io.github.chad2li.audit.storage.es")
                .withBean("customStorageProvider", AuditStorageProvider.class, () -> provider("custom"))
                .run(ctx -> {
                    assertSame(STORE, ctx.getBean(AuditStore.class));
                    assertSame(CLEANER, ctx.getBean(AuditCleaner.class));
                });
    }

    @Test
    void duplicateProviderIdsFailStartup() {
        AuditStoreSelectionTest.runner("io.github.chad2li.audit.storage.db",
                        "io.github.chad2li.audit.storage.es")
                .withBean("providerA", AuditStorageProvider.class, () -> provider("dup"))
                .withBean("providerB", AuditStorageProvider.class, () -> provider("dup"))
                .run(ctx -> {
                    assertNotNull(ctx.getStartupFailure());
                    String message = NestedExceptionUtils.getMostSpecificCause(
                            ctx.getStartupFailure()).getMessage();
                    assertTrue(message.contains("Duplicate AuditStorageProvider id"), message);
                });
    }

    @Test
    void blankProviderIdFailsStartup() {
        AuditStoreSelectionTest.runner("io.github.chad2li.audit.storage.db",
                        "io.github.chad2li.audit.storage.es")
                .withBean("providerBlank", AuditStorageProvider.class, () -> provider(" "))
                .run(ctx -> {
                    assertNotNull(ctx.getStartupFailure());
                    String message = NestedExceptionUtils.getMostSpecificCause(
                            ctx.getStartupFailure()).getMessage();
                    assertTrue(message.contains("id must not be blank"), message);
                });
    }

    @Test
    void businessCleanerOverridesProviderCleaner() {
        AuditCleaner custom = new AuditCleaner() {
            @Override public CleanResult cleanExpired() { return new CleanResult(1, 1, false); }
            @Override public CleanResult cleanBefore(long epochMillis, int batchSize) {
                return new CleanResult(0, 0, false);
            }
        };
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.registerBean("customStorageProvider", AuditStorageProvider.class, () -> provider("custom"));
        ctx.registerBean("customCleaner", AuditCleaner.class, () -> custom);
        ctx.register(AuditCoreAutoConfiguration.class, AuditAdvisorAutoConfiguration.class,
                AuditStorageAutoConfiguration.class);
        ctx.refresh();
        try {
            assertSame(custom, ctx.getBean(AuditCleaner.class));
        } finally {
            ctx.close();
        }
    }
}
