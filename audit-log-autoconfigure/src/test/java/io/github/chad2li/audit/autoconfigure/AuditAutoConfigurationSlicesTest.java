package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditStore;
import org.junit.jupiter.api.Test;
import org.springframework.aop.Advisor;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.MapPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditAutoConfigurationSlicesTest {
    private static final AuditStore STORE = events -> { };

    @Test
    void basePackagesEmptyDisablesAdvisor() {
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        ctx.registerBean("jdbc", org.springframework.jdbc.core.JdbcTemplate.class,
                () -> AuditStoreSelectionTest.h2Jdbc("slices_empty_base"));
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("empty-base",
                java.util.Collections.<String, Object>singletonMap("audit.base-packages", "")));
        ctx.refresh();
        try {
            assertEquals(0, ctx.getBeanNamesForType(Advisor.class).length);
        } finally {
            ctx.close();
        }
    }

    @Test
    void basePackagesPresentCreatesAdvisor() {
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        ctx.registerBean("jdbc", org.springframework.jdbc.core.JdbcTemplate.class,
                () -> AuditStoreSelectionTest.h2Jdbc("slices_base"));
        ctx.refresh();
        try {
            assertEquals(1, ctx.getBeanNamesForType(Advisor.class).length);
        } finally {
            ctx.close();
        }
    }

    @Test
    void dbConfigEnabledWithoutJdbcTemplateFails() {
        AuditStoreSelectionTest.runner("io.github.chad2li.audit.storage.db", "io.github.chad2li.audit.storage.es")
                .withBean("customStore", AuditStore.class, () -> STORE)
                .withPropertyValues("audit.config.db-enabled=true")
                .run(ctx -> {
                    assertNotNull(ctx.getStartupFailure());
                    String message = NestedExceptionUtils.getMostSpecificCause(
                            ctx.getStartupFailure()).getMessage();
                    assertTrue(message.contains("JdbcTemplate"), message);
                });
    }

    @Test
    void dbConfigEnabledWithoutModuleFails() {
        new ApplicationContextRunner()
                .withClassLoader(new FilteredClassLoader("io.github.chad2li.audit.storage.db",
                        "io.github.chad2li.audit.storage.es", "io.github.chad2li.audit.config.db"))
                .withUserConfiguration(AuditCoreAutoConfiguration.class,
                        AuditStorageAutoConfiguration.class, AuditJdbcConfigAutoConfiguration.class)
                .withPropertyValues("audit.base-packages=io.github.chad2li.audit.testfixture",
                        "audit.config.db-enabled=true")
                .withBean("customStore", AuditStore.class, () -> STORE)
                .run(ctx -> {
                    assertNotNull(ctx.getStartupFailure());
                    String message = NestedExceptionUtils.getMostSpecificCause(
                            ctx.getStartupFailure()).getMessage();
                    assertTrue(message.contains("audit-log-config-db"), message);
                });
    }

    @Test
    void mybatisClassesAbsentSkipsMybatisConfiguration() {
        new ApplicationContextRunner()
                .withClassLoader(new FilteredClassLoader("org.apache.ibatis",
                        "io.github.chad2li.audit.storage.db", "io.github.chad2li.audit.storage.es"))
                .withUserConfiguration(AuditCoreAutoConfiguration.class,
                        AuditStorageAutoConfiguration.class, AuditMybatisAutoConfiguration.class)
                .withBean("customStore", AuditStore.class, () -> STORE)
                .run(context -> {
                    assertFalse(context.containsBean("mybatisDbChangeInterceptor"));
                    assertFalse(context.containsBean("mybatisDbChangeSource"));
                });
    }

    @Test
    void advisorAutoConfigurationDoesNotForceAspectJProxyTargetClass() {
        assertFalse(AuditAdvisorAutoConfiguration.class
                        .isAnnotationPresent(org.springframework.context.annotation.EnableAspectJAutoProxy.class),
                "auto-configuration must not enable AspectJ proxying or force CGLIB on the host");
    }

    @Test
    void importsFileListsAllConfigurationClasses() throws Exception {
        String resource = "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                getClass().getClassLoader().getResourceAsStream(resource), java.nio.charset.StandardCharsets.UTF_8))) {
            String content = reader.lines().reduce("", (a, b) -> a + b + "\n");
            assertTrue(content.contains("AuditCoreAutoConfiguration"));
            assertTrue(content.contains("AuditAdvisorAutoConfiguration"));
            assertTrue(content.contains("AuditAnnotationAutoConfiguration"));
            assertTrue(content.contains("AuditJdbcConfigAutoConfiguration"));
            assertTrue(content.contains("AuditMybatisAutoConfiguration"));
            assertTrue(content.contains("AuditStorageAutoConfiguration"));
        }
    }
}
