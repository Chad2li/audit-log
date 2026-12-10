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
    void masksSensitiveValue() {
        assertEquals("138****5678", sandbox.evaluate("#fn.mask('PHONE', '13812345678')", new HashMap<String, Object>()));
    }
}
