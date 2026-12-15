package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.config.annotation.AuditAnnotationAutoConfiguration;
import io.github.chad2li.audit.config.db.JdbcAuditConfigAutoConfiguration;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.intercept.mybatis.MybatisAuditAutoConfiguration;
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
                        AuditStorageAutoConfiguration.class, AuditJdbcConfigMissingAutoConfiguration.class)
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
                        AuditStorageAutoConfiguration.class, MybatisAuditAutoConfiguration.class)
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
    void importsFilesListAllConfigurationClasses() throws Exception {
        String resource = "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";
        StringBuilder content = new StringBuilder();
        java.util.Enumeration<java.net.URL> resources =
                getClass().getClassLoader().getResources(resource);
        while (resources.hasMoreElements()) {
            java.net.URL url = resources.nextElement();
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(url.openStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    content.append(line).append('\n');
                }
            }
        }
        String all = content.toString();
        assertTrue(all.contains("io.github.chad2li.audit.autoconfigure.AuditCoreAutoConfiguration"), all);
        assertTrue(all.contains("io.github.chad2li.audit.autoconfigure.AuditAdvisorAutoConfiguration"), all);
        assertTrue(all.contains("io.github.chad2li.audit.autoconfigure.AuditJdbcConfigMissingAutoConfiguration"), all);
        assertTrue(all.contains("io.github.chad2li.audit.autoconfigure.AuditStorageAutoConfiguration"), all);
        assertTrue(all.contains("io.github.chad2li.audit.config.annotation.AuditAnnotationAutoConfiguration"), all);
        assertTrue(all.contains("io.github.chad2li.audit.config.db.JdbcAuditConfigAutoConfiguration"), all);
        assertTrue(all.contains("io.github.chad2li.audit.intercept.mybatis.MybatisAuditAutoConfiguration"), all);
        assertTrue(all.contains("io.github.chad2li.audit.storage.db.JdbcAuditStorageAutoConfiguration"), all);
        assertTrue(all.contains("io.github.chad2li.audit.storage.es.EsAuditStorageAutoConfiguration"), all);
    }
}
