package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.spel.AuditFunctionRegistry;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditFunctionRegistryWiringTest {

    public static class DemoFunctions {
        public String upper(String value) {
            return value == null ? null : value.toUpperCase();
        }
    }

    @Test
    void registeredFunctionsAreCallableThroughSandboxBean() {
        AnnotationConfigApplicationContext ctx = AuditStoreSelectionTest.context();
        AuditFunctionRegistry registry = new AuditFunctionRegistry()
                .register("fn", new DemoFunctions());
        ctx.registerBean("auditFunctions", AuditFunctionRegistry.class, () -> registry);
        ctx.registerBean("jdbc", org.springframework.jdbc.core.JdbcTemplate.class,
                () -> AuditStoreSelectionTest.h2Jdbc("functions_wiring"));
        ctx.refresh();
        try {
            SpelSandbox sandbox = ctx.getBean(SpelSandbox.class);
            assertEquals("ABC", sandbox.evaluate("#fn.upper('abc')", new HashMap<String, Object>()));
        } finally {
            ctx.close();
        }
    }
}
