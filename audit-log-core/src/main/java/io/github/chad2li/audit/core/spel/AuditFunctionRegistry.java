package io.github.chad2li.audit.core.spel;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 宿主注册的 SpEL 函数表。注册进来的对象会以变量名暴露给表达式，
 * 并且只有注册表中的对象允许被表达式调用。
 */
public class AuditFunctionRegistry {
    private final Map<String, Object> functions = new LinkedHashMap<String, Object>();

    public AuditFunctionRegistry register(String name, Object function) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("function name must not be blank");
        }
        if (function == null) {
            throw new IllegalArgumentException("function must not be null: " + name);
        }
        functions.put(name.trim(), function);
        return this;
    }

    public Map<String, Object> functions() {
        return Collections.unmodifiableMap(functions);
    }
}
