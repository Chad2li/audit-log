package io.github.chad2li.audit.intercept.mybatis;

import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.spi.DbChanges;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class DbChangeScope {
    private static final ThreadLocal<Deque<Scope>> SCOPES = new ThreadLocal<Deque<Scope>>() {
        @Override protected Deque<Scope> initialValue() { return new ArrayDeque<Scope>(); }
    };

    private DbChangeScope() { }

    public static void begin(Set<String> tables) {
        begin((MethodInfo) null, tables);
    }

    public static void begin(Map<String, DbLogTableConfig> tables) {
        begin((MethodInfo) null, tables);
    }

    public static void begin(MethodInfo method, Set<String> tables) {
        Map<String, DbLogTableConfig> configs = new LinkedHashMap<String, DbLogTableConfig>();
        if (tables != null) {
            for (String table : tables) {
                configs.put(table, new DbLogTableConfig());
            }
        }
        begin(method, configs);
    }

    public static void begin(MethodInfo method, Map<String, DbLogTableConfig> tables) {
        Map<String, DbLogTableConfig> configs = new LinkedHashMap<String, DbLogTableConfig>();
        if (tables != null) {
            for (Map.Entry<String, DbLogTableConfig> entry : tables.entrySet()) {
                configs.put(entry.getKey(),
                        entry.getValue() == null ? new DbLogTableConfig() : entry.getValue());
            }
        }
        SCOPES.get().push(new Scope(method, configs));
    }

    /** 当前线程是否存在已开启的作用域；没有时拦截器不应解析任何语句。 */
    public static boolean active() {
        return !SCOPES.get().isEmpty();
    }

    public static boolean allows(String table) {
        Scope scope = SCOPES.get().peek();
        return scope != null && scope.configs.containsKey(table);
    }

    public static DbLogTableConfig options(String table) {
        Scope scope = SCOPES.get().peek();
        if (scope == null) {
            return new DbLogTableConfig();
        }
        DbLogTableConfig config = scope.configs.get(table);
        return config == null ? new DbLogTableConfig() : config;
    }

    public static MethodInfo currentMethod() {
        Scope scope = SCOPES.get().peek();
        return scope == null ? null : scope.method;
    }

    public static void record(String table, DbChanges.RowDiff row) {
        Scope scope = SCOPES.get().peek();
        if (scope != null) {
            scope.changes.addRow(table, row);
        }
    }

    public static void truncated(String table, int rowCount) {
        Scope scope = SCOPES.get().peek();
        if (scope != null) {
            scope.changes.markTruncated(table, rowCount);
        }
    }

    public static void skip(String table, String reason) {
        Scope scope = SCOPES.get().peek();
        if (scope != null) {
            scope.changes.skip(table, reason);
        }
    }

    public static DbChanges drain() {
        Deque<Scope> scopes = SCOPES.get();
        if (scopes.isEmpty()) {
            return new DbChanges();
        }
        return scopes.pop().changes;
    }

    public static void clear() {
        SCOPES.remove();
    }

    private static class Scope {
        final MethodInfo method;
        final Map<String, DbLogTableConfig> configs;
        final DbChanges changes = new DbChanges();
        Scope(MethodInfo method, Map<String, DbLogTableConfig> configs) {
            this.method = method;
            this.configs = Collections.unmodifiableMap(
                    new LinkedHashMap<String, DbLogTableConfig>(configs));
        }
    }
}
