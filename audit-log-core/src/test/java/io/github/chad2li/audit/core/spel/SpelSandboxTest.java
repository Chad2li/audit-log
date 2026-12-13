package io.github.chad2li.audit.core.spel;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SpelSandboxTest {
    private final SpelSandbox sandbox = new SpelSandbox();

    @Test
    void evaluatesArgsAndNestedMap() {
        Map<String, Object> user = new HashMap<String, Object>();
        user.put("name", "张三");
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("args", new Object[]{user});
        vars.put("collect", java.util.Collections.singletonMap("user", user));
        assertEquals("张三", sandbox.evaluate("#args[0].name", vars));
        assertEquals("张三", sandbox.evaluate("#collect.user.name", vars));
    }

    @Test
    void rejectsCodeExecutionExpressions() {
        Map<String, Object> vars = new HashMap<String, Object>();
        assertThrows(AuditSpelException.class, () -> sandbox.evaluate("T(java.lang.Runtime).getRuntime()", vars));
        assertThrows(AuditSpelException.class, () -> sandbox.evaluate("new java.util.Date()", vars));
        assertThrows(AuditSpelException.class, () -> sandbox.evaluate("@someBean.foo()", vars));
    }

    @Test
    void allowsLiteralsContainingForbiddenSubstrings() {
        Map<String, Object> user = new HashMap<String, Object>();
        user.put("email", "admin@corp.com");
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("user", user);
        assertEquals(Boolean.TRUE,
                sandbox.evaluate("#user.email == 'admin@corp.com'", vars));
        assertEquals("new york", sandbox.evaluate("'new york'", vars));
        assertEquals("T(x)", sandbox.evaluate("'T(x)'", vars));
    }

    @Test
    void rejectsInstanceMethodCallsOnBusinessValues() {
        Map<String, Object> user = new HashMap<String, Object>();
        user.put("name", "张三");
        Map<String, Object> vars = new HashMap<String, Object>();
        vars.put("args", new Object[]{user, new java.util.ArrayList<String>()});
        assertThrows(AuditSpelException.class, () -> sandbox.evaluate("#args[0].clear()", vars));
        assertThrows(AuditSpelException.class, () -> sandbox.evaluate("#args[1].add('x')", vars));
        assertThrows(AuditSpelException.class, () -> sandbox.evaluate("#args[0].name.toUpperCase()", vars));
    }

    @Test
    void callsOnlyRegisteredFunctions() {
        AuditFunctionRegistry registry = new AuditFunctionRegistry();
        registry.register("fn", new TestFunctions());
        SpelSandbox withFunctions = new SpelSandbox(registry);

        Map<String, Object> vars = new HashMap<String, Object>();
        assertEquals(7L, withFunctions.evaluate("#fn.now()", vars));
        assertEquals("ABC", withFunctions.evaluate("#fn.upper('abc')", vars));
    }

    @Test
    void unregisteredFunctionNamespaceIsRejected() {
        Map<String, Object> vars = new HashMap<String, Object>();
        assertThrows(AuditSpelException.class, () -> sandbox.evaluate("#fn.now()", vars));
    }

    public static class TestFunctions {
        public long now() {
            return 7L;
        }

        public String upper(String value) {
            return value == null ? null : value.toUpperCase();
        }
    }
}
