package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.config.annotation.AuditAnnotationAutoConfiguration;
import io.github.chad2li.audit.config.db.JdbcAuditConfigAutoConfiguration;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.intercept.mybatis.MybatisAuditAutoConfiguration;
import io.github.chad2li.audit.storage.db.JdbcAuditStorageAutoConfiguration;
import io.github.chad2li.audit.storage.es.EsAuditStorageAutoConfiguration;
import io.github.chad2li.audit.storage.db.JdbcAuditStore;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditDocument;
import io.github.chad2li.audit.storage.es.EsAuditStore;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditStoreSelectionTest {
    static class FakeEsAuditClient implements EsAuditClient {
        @Override public void bulkIndex(String index, List<EsAuditDocument> documents) { }
        @Override public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) { return 0; }
        @Override public boolean indexExists(String index) { return true; }
        @Override public void createIndex(String index, String createIndexBody) { }
    }

    static AnnotationConfigApplicationContext context() {
        return context(true);
    }

    static AnnotationConfigApplicationContext context(boolean enabled) {
        Map<String, Object> props = new HashMap<String, Object>();
        props.put("audit.enabled", String.valueOf(enabled));
        props.put("audit.base-packages", "io.github.chad2li.audit.testfixture");
        props.put("audit.async", "false");
        props.put("audit.dead-letter.path", "target/test-dead-letter.log");
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", props));
        ctx.register(AuditCoreAutoConfiguration.class, AuditAdvisorAutoConfiguration.class,
                AuditAnnotationAutoConfiguration.class, JdbcAuditConfigAutoConfiguration.class,
                AuditJdbcConfigMissingAutoConfiguration.class, MybatisAuditAutoConfiguration.class,
                AuditStorageAutoConfiguration.class, JdbcAuditStorageAutoConfiguration.class,
                EsAuditStorageAutoConfiguration.class);
        return ctx;
    }

    static boolean hidden(String[] prefixes, String className) {
        for (String prefix : prefixes) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    static ApplicationContextRunner runner(String... hiddenClassPrefixes) {
        java.util.List<Class<?>> configs = new java.util.ArrayList<Class<?>>();
        configs.add(AuditCoreAutoConfiguration.class);
        configs.add(AuditAdvisorAutoConfiguration.class);
        if (!hidden(hiddenClassPrefixes, "io.github.chad2li.audit.config.annotation")) {
            configs.add(AuditAnnotationAutoConfiguration.class);
        }
        if (!hidden(hiddenClassPrefixes, "io.github.chad2li.audit.config.db")) {
            configs.add(JdbcAuditConfigAutoConfiguration.class);
        }
        configs.add(AuditJdbcConfigMissingAutoConfiguration.class);
        if (!hidden(hiddenClassPrefixes, "io.github.chad2li.audit.intercept.mybatis")) {
            configs.add(MybatisAuditAutoConfiguration.class);
        }
        configs.add(AuditStorageAutoConfiguration.class);
        if (!hidden(hiddenClassPrefixes, "io.github.chad2li.audit.storage.db")) {
            configs.add(JdbcAuditStorageAutoConfiguration.class);
        }
        if (!hidden(hiddenClassPrefixes, "io.github.chad2li.audit.storage.es")) {
            configs.add(EsAuditStorageAutoConfiguration.class);
        }
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(configs.toArray(new Class<?>[0]))
                .withPropertyValues(
                        "audit.enabled=true",
                        "audit.base-packages=io.github.chad2li.audit.testfixture",
                        "audit.async=false",
                        "audit.dead-letter.path=target/test-dead-letter.log");
        if (hiddenClassPrefixes.length > 0) {
            runner = runner.withClassLoader(new FilteredClassLoader(hiddenClassPrefixes));
        }
        return runner;
    }

    static JdbcTemplate h2Jdbc(String name) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        return new JdbcTemplate(dataSource);
    }

    private static String failureMessage(AnnotationConfigApplicationContext ctx) {
        BeansException ex = assertThrows(BeansException.class, ctx::refresh);
        return NestedExceptionUtils.getMostSpecificCause(ex).getMessage();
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
    void esClientSelectsEsStore() {
        runner("io.github.chad2li.audit.storage.db")
                .withBean("fakeEsClient", EsAuditClient.class, FakeEsAuditClient::new)
                .run(ctx -> assertInstanceOf(EsAuditStore.class, ctx.getBean(AuditStore.class)));
    }

    @Test
    void noStoreFailsStartupWithActionableMessage() {
        AnnotationConfigApplicationContext ctx = context();
        String message = failureMessage(ctx);
        assertTrue(message.contains("No audit store"), message);
        assertTrue(message.contains("JdbcTemplate"), message);
        assertTrue(message.contains("EsAuditClient"), message);
        ctx.close();
    }

    @Test
    void twoBackendsFailStartup() {
        AnnotationConfigApplicationContext ctx = context();
        ctx.registerBean("jdbc", JdbcTemplate.class, () -> h2Jdbc("store_two"));
        ctx.registerBean("fakeEsClient", EsAuditClient.class, FakeEsAuditClient::new);
        String message = failureMessage(ctx);
        assertTrue(message.contains("db"), message);
        assertTrue(message.contains("es"), message);
        ctx.close();
    }

    @Test
    void businessStoreIsUsedAlone() {
        AuditStore custom = events -> { };
        runner("io.github.chad2li.audit.storage.db", "io.github.chad2li.audit.storage.es")
                .withBean("customStore", AuditStore.class, () -> custom)
                .run(ctx -> assertSame(custom, ctx.getBean(AuditStore.class)));
    }

    @Test
    void businessPrimaryStoreIsNotAmbiguous() {
        AuditStore custom = events -> { };
        runner("io.github.chad2li.audit.storage.db", "io.github.chad2li.audit.storage.es")
                .withBean("customStore", AuditStore.class, () -> custom,
                        beanDefinition -> beanDefinition.setPrimary(true))
                .run(ctx -> assertSame(custom, ctx.getBean(AuditStore.class)));
    }

    @Test
    void declaredDbWithoutJdbcTemplateFailsEvenWithBusinessStore() {
        AuditStore custom = events -> { };
        runner()
                .withBean("customStore", AuditStore.class, () -> custom)
                .run(ctx -> {
                    assertNotNull(ctx.getStartupFailure());
                    String message = NestedExceptionUtils.getMostSpecificCause(
                            ctx.getStartupFailure()).getMessage();
                    assertTrue(message.contains("incomplete"), message);
                    assertTrue(message.contains("JdbcTemplate"), message);
                });
    }

    @Test
    void businessStorePlusBackendFails() {
        AuditStore custom = events -> { };
        AnnotationConfigApplicationContext ctx = context();
        ctx.registerBean("customStore", AuditStore.class, () -> custom);
        ctx.registerBean("jdbc", JdbcTemplate.class, () -> h2Jdbc("store_business_plus"));
        String message = failureMessage(ctx);
        assertTrue(message.contains("customStore"), message);
        assertTrue(message.contains("db"), message);
        ctx.close();
    }

    @Test
    void disabledAuditDoesNotRequireStore() {
        AnnotationConfigApplicationContext ctx = context(false);
        ctx.refresh();
        try {
            assertEquals(0, ctx.getBeanNamesForType(AuditStore.class).length);
        } finally {
            ctx.close();
        }
    }
}
