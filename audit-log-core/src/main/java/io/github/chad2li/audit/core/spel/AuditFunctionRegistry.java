package io.github.chad2li.audit.core.spel;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 宿主注册的 SpEL 函数表。注册进来的对象会以变量名暴露给表达式，
 * 并且只有注册表中的对象允许被表达式调用。
 *
 * <p>内部使用不可变快照并原子替换；{@link SpelSandbox} 在构造时冻结一份快照。</p>
 */
public class AuditFunctionRegistry {
    private final Object lock = new Object();
    private volatile Map<String, Object> functions =
            Collections.unmodifiableMap(new LinkedHashMap<String, Object>());
    private volatile long version;

    public AuditFunctionRegistry register(String name, Object function) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("function name must not be blank");
        }
        if (function == null) {
            throw new IllegalArgumentException("function must not be null: " + name);
        }
        String key = name.trim();
        synchronized (lock) {
            Map<String, Object> copy = new LinkedHashMap<String, Object>(functions);
            copy.put(key, function);
            functions = Collections.unmodifiableMap(copy);
            version++;
        }
        return this;
    }

    /** 返回不可变快照，调用方修改注册表不会影响已返回的视图。 */
    public Map<String, Object> functions() {
        return functions;
    }

    public long version() {
        return version;
    }
}
