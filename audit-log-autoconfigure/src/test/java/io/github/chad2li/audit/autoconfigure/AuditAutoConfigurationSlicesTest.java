package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spi.AuditStore;
import org.junit.jupiter.api.Test;
import org.springframework.aop.Advisor;
import org.springframework.beans.BeansException;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
        Map<String, Object> props = new HashMap<String, Object>();
        props.put("audit.enabled", "true");
        props.put("audit.base-packages", "io.github.chad2li.audit.testfixture");
        props.put("audit.config.db-enabled", "true");
        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("db-config", props));
        ctx.registerBean("customStore", AuditStore.class, () -> STORE);
        ctx.register(AuditCoreAutoConfiguration.class, AuditStorageAutoConfiguration.class,
                AuditJdbcConfigAutoConfiguration.class);
        BeansException ex = assertThrows(BeansException.class, ctx::refresh);
        String message = NestedExceptionUtils.getMostSpecificCause(ex).getMessage();
        assertTrue(message.contains("JdbcTemplate"), message);
        ctx.close();
    }

    @Test
    void mybatisClassesAbsentSkipsMybatisConfiguration() {
        new ApplicationContextRunner()
                .withClassLoader(new FilteredClassLoader("org.apache.ibatis"))
                .withUserConfiguration(AuditCoreAutoConfiguration.class,
                        AuditStorageAutoConfiguration.class, AuditMybatisAutoConfiguration.class)
                .withBean("customStore", AuditStore.class, () -> STORE)
                .run(context -> {
                    assertFalse(context.containsBean("mybatisDbChangeInterceptor"));
                    assertFalse(context.containsBean("mybatisDbChangeSource"));
                });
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
