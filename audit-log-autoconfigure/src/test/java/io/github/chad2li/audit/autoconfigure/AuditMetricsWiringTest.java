package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.engine.AuditEngine;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertSame;

class AuditMetricsWiringTest {

    @Test
    void customAuditMetricsIsWiredIntoEngine() throws Exception {
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        AuditMetrics metrics = new AuditMetrics() { };
        ctx.registerBean("customMetrics", AuditMetrics.class, () -> metrics);
        ctx.registerBean("jdbc", org.springframework.jdbc.core.JdbcTemplate.class,
                () -> AuditStoreSelectionTest.h2Jdbc("metrics_wiring"));
        ctx.refresh();
        try {
            AuditEngine engine = ctx.getBean(AuditEngine.class);
            Field supportField = AuditEngine.class.getDeclaredField("support");
            supportField.setAccessible(true);
            Object support = supportField.get(engine);
            Field field = support.getClass().getDeclaredField("metrics");
            field.setAccessible(true);
            assertSame(metrics, field.get(support));
        } finally {
            ctx.close();
        }
    }
}
