package io.github.chad2li.audit.intercept.mybatis;

import io.github.chad2li.audit.core.engine.DbPlan;
import io.github.chad2li.audit.core.engine.DbRowChange;
import io.github.chad2li.audit.core.engine.TableAuditEngine;
import io.github.chad2li.audit.core.spi.DbValueComparator;
import io.github.chad2li.audit.core.spi.DbValueComparatorRegistry;
import io.github.chad2li.audit.core.spi.DbValueComparators;
import io.github.chad2li.audit.core.spi.DbValueContext;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.plugin.Signature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * 表级审计 MyBatis 插件：只拦截 Executor.update，按表规则采集 INSERT/UPDATE/DELETE
 * 的逐行变更。任何审计侧异常只记日志/指标，不影响业务 SQL 的结果与异常。
 */
@Intercepts({@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class})})
public class MybatisDbChangeInterceptor implements Interceptor {
    private static final Logger log = LoggerFactory.getLogger(MybatisDbChangeInterceptor.class);
    private static final Set<String> AUDIT_TABLES = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("audit_log", "audit_log_extra", "audit_item", "audit_rule")));

    private final DbValueComparatorRegistry comparators;
    private final TableAuditEngine engine;

    public MybatisDbChangeInterceptor() {
        this(new DbValueComparatorRegistry(), null);
    }

    public MybatisDbChangeInterceptor(DbValueComparatorRegistry comparators) {
        this(comparators, null);
    }

    public MybatisDbChangeInterceptor(TableAuditEngine engine) {
        this(new DbValueComparatorRegistry(), engine);
    }

    public MybatisDbChangeInterceptor(DbValueComparatorRegistry comparators, TableAuditEngine engine) {
        this.comparators = comparators == null ? new DbValueComparatorRegistry() : comparators;
        this.engine = engine;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        long start = System.currentTimeMillis();
        if (engine == null || !engine.isActive()) {
            // 快速路径：没有启用 DB 规则时不解析 SQL
            return invocation.proceed();
        }
        Object[] args = invocation.getArgs();
        MappedStatement ms = args.length > 0 ? (MappedStatement) args[0] : null;
        Object parameter = args.length > 1 ? args[1] : null;
        if (ms == null) {
            return invocation.proceed();
        }
        String operation = operation(ms.getSqlCommandType());
        if (operation == null) {
            return invocation.proceed();
        }
        BoundSql boundSql = ms.getBoundSql(parameter);
        SqlSupport.ParsedSql parsed = SqlSupport.parse(boundSql.getSql());
        String table = parsed.table;
        if (table == null) {
            return invocation.proceed();
        }
        if (AUDIT_TABLES.contains(bareTableName(table).toLowerCase(Locale.ROOT))) {
            engine.recordSkipped();
            return invocation.proceed();
        }
        DbPlan plan = engine.plan(table, operation);
        if (plan == null) {
            return invocation.proceed();
        }
        if (parsed.unsafeReason != null) {
            engine.recordSkipped();
            return invocation.proceed();
        }
        if (isBatchExecutor(invocation.getTarget())) {
            engine.recordSkipped();
            return invocation.proceed();
        }

        List<Map<String, Object>> originals = Collections.emptyList();
        int preCount = -1;
        if (SqlCommandType.UPDATE == ms.getSqlCommandType()
                || SqlCommandType.DELETE == ms.getSqlCommandType()) {
            try {
                Connection connection = connection(invocation);
                originals = SqlSupport.query(connection, parsed, boundSql, parameter, plan.getFetchLimit());
                if (originals.size() >= plan.getFetchLimit()) {
                    try {
                        preCount = SqlSupport.count(connection, parsed, boundSql, parameter);
                    } catch (Exception e) {
                        log.warn("count original rows failed, table={}, operation={}", table, operation, e);
                    }
                }
            } catch (Exception e) {
                engine.recordSkipped();
                log.warn("query original rows failed, table={}, operation={}", table, operation, e);
                return invocation.proceed();
            }
            if (originals.isEmpty()) {
                return invocation.proceed();
            }
        }

        Object result = invocation.proceed();
        int affected = affectedRows(result);

        try {
            Connection connection = connection(invocation);
            List<DbRowChange> rows = new ArrayList<DbRowChange>();
            int totalRows;
            if (SqlCommandType.INSERT == ms.getSqlCommandType()) {
                int mappedRows = collectInsert(ms, parsed, boundSql, parameter, plan, rows);
                if (affected >= 0) {
                    if (affected == 0) {
                        rows.clear();
                        totalRows = 0;
                    } else {
                        if (affected < rows.size()) {
                            log.warn("insert affected rows less than mapped rows, table={}, affected={}, mapped={}",
                                    table, affected, rows.size());
                            rows = filterInsertedRows(connection, parsed, plan, rows);
                            if (rows.size() > affected) {
                                rows = new ArrayList<DbRowChange>(rows.subList(0, affected));
                            }
                        }
                        totalRows = affected;
                    }
                } else {
                    totalRows = mappedRows;
                }
            } else if (SqlCommandType.DELETE == ms.getSqlCommandType()) {
                totalRows = resolveTotalRows(affected, preCount, originals.size(), plan.getFetchLimit());
                for (Map<String, Object> original : originals) {
                    rows.add(new DbRowChange(table, "DELETE", original,
                            new LinkedHashMap<String, Object>(), new LinkedHashMap<String, Object>()));
                }
            } else {
                totalRows = resolveTotalRows(affected, preCount, originals.size(), plan.getFetchLimit());
                for (Map<String, Object> original : originals) {
                    Map<String, Object> updated = queryUpdated(connection, parsed, boundSql, parameter,
                            original, plan.getPrimaryKey());
                    if (updated == null) {
                        engine.recordMissing();
                        continue;
                    }
                    Map<String, Object> changed = changedColumns(table, original, updated, plan);
                    if (changed.isEmpty()) {
                        continue;
                    }
                    rows.add(new DbRowChange(table, "UPDATE", original, updated, changed));
                }
            }
            engine.publish(plan, rows, totalRows, start);
        } catch (Exception e) {
            engine.recordError();
            log.warn("collect db audit rows failed, table={}, operation={}", table, operation, e);
        }
        return result;
    }

    private String bareTableName(String table) {
        int dot = table.lastIndexOf('.');
        return dot >= 0 ? table.substring(dot + 1) : table;
    }

    private int affectedRows(Object result) {
        if (result instanceof Number) {
            return ((Number) result).intValue();
        }
        return -1;
    }

    private String operation(SqlCommandType type) {
        if (type == SqlCommandType.INSERT) {
            return "INSERT";
        }
        if (type == SqlCommandType.UPDATE) {
            return "UPDATE";
        }
        if (type == SqlCommandType.DELETE) {
            return "DELETE";
        }
        return null;
    }

    private Connection connection(Invocation invocation) throws Exception {
        return ((Executor) invocation.getTarget()).getTransaction().getConnection();
    }

    private int resolveTotalRows(int affected, int preCount, int fetched, int fetchLimit) {
        if (affected >= 0) {
            return affected;
        }
        if (preCount >= 0) {
            return Math.max(preCount, fetched);
        }
        return fetched < fetchLimit ? fetched : fetched + 1;
    }

    private int collectInsert(MappedStatement ms, SqlSupport.ParsedSql parsed, BoundSql boundSql,
                              Object parameter, DbPlan plan, List<DbRowChange> rows) {
        List<org.apache.ibatis.mapping.ParameterMapping> mappings = boundSql.getParameterMappings();
        int columns = parsed.insertColumns.size();
        if (!parsed.insertValues || columns == 0 || mappings.isEmpty() || mappings.size() % columns != 0) {
            engine.recordSkipped();
            return 0;
        }
        int totalRows = mappings.size() / columns;
        int toRead = Math.min(totalRows, plan.getFetchLimit());
        List<Map<String, Object>> insertedRows = new ArrayList<Map<String, Object>>();
        for (int row = 0; row < toRead; row++) {
            Map<String, Object> inserted = new LinkedHashMap<String, Object>();
            for (int column = 0; column < columns; column++) {
                org.apache.ibatis.mapping.ParameterMapping mapping = mappings.get(row * columns + column);
                inserted.put(parsed.insertColumns.get(column),
                        SqlSupport.resolve(parameter, mapping.getProperty(), boundSql));
            }
            insertedRows.add(inserted);
        }
        fillGeneratedKeys(ms, boundSql, parameter, insertedRows);
        for (Map<String, Object> inserted : insertedRows) {
            rows.add(new DbRowChange(parsed.table, "INSERT", new LinkedHashMap<String, Object>(),
                    inserted, new LinkedHashMap<String, Object>(inserted)));
        }
        return totalRows;
    }

    private void fillGeneratedKeys(MappedStatement ms, BoundSql boundSql, Object parameter,
                                   List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return;
        }
        String[] keyProperties = ms.getKeyProperties();
        if (keyProperties == null || keyProperties.length == 0) {
            return;
        }
        String[] keyColumns = ms.getKeyColumns();
        for (int i = 0; i < keyProperties.length; i++) {
            String keyProperty = keyProperties[i];
            if (keyProperty == null || keyProperty.trim().isEmpty()) {
                continue;
            }
            String column = keyColumns != null && i < keyColumns.length
                    && keyColumns[i] != null && !keyColumns[i].trim().isEmpty()
                    ? keyColumns[i].trim() : lastSegment(keyProperty);
            Object value = SqlSupport.resolve(parameter, keyProperty, boundSql);
            if (value == null) {
                continue;
            }
            if (value instanceof Collection && ((Collection<?>) value).size() == rows.size() && rows.size() > 1) {
                int index = 0;
                for (Object item : (Collection<?>) value) {
                    putIfMissing(rows.get(index++), column, item);
                }
            } else if (rows.size() == 1) {
                putIfMissing(rows.get(0), column, value);
            }
        }
    }

    private void putIfMissing(Map<String, Object> row, String column, Object value) {
        if (value == null) {
            return;
        }
        if (!row.containsKey(column) || row.get(column) == null) {
            row.put(column, value);
        }
    }

    private String lastSegment(String property) {
        int dot = property.lastIndexOf('.');
        return dot >= 0 ? property.substring(dot + 1) : property;
    }

    /**
     * INSERT IGNORE 等部分行被忽略时，按主键回查现有行并与插入值比较，剔除明显未插入的行。
     * 无法判定（无主键值或回查失败）时保守保留。
     */
    private List<DbRowChange> filterInsertedRows(Connection connection, SqlSupport.ParsedSql parsed,
                                                 DbPlan plan, List<DbRowChange> rows) {
        String tableRef = parsed.tableRef != null ? parsed.tableRef : parsed.table;
        String primaryKey = plan.getPrimaryKey();
        List<DbRowChange> kept = new ArrayList<DbRowChange>();
        for (DbRowChange row : rows) {
            Map<String, Object> inserted = row.getUpdated();
            Object key = valueIgnoreCase(inserted, primaryKey);
            if (key == null) {
                kept.add(row);
                continue;
            }
            Map<String, Object> existing;
            try {
                existing = SqlSupport.queryById(connection, tableRef, primaryKey, key);
            } catch (Exception e) {
                log.warn("query inserted row failed, table={}, primaryKey={}, value={}",
                        parsed.table, primaryKey, key, e);
                kept.add(row);
                continue;
            }
            if (existing == null) {
                continue;
            }
            boolean matches = true;
            for (Map.Entry<String, Object> entry : inserted.entrySet()) {
                Object expected = entry.getValue();
                if (expected == null) {
                    continue;
                }
                Object actual = valueIgnoreCase(existing, entry.getKey());
                if (!DbValueComparators.defaultEquals(expected, actual)) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                kept.add(row);
            }
        }
        return kept;
    }

    private Map<String, Object> queryUpdated(Connection connection, SqlSupport.ParsedSql parsed,
                                             BoundSql boundSql, Object parameter,
                                             Map<String, Object> original, String primaryKey) {
        String tableRef = parsed.tableRef != null ? parsed.tableRef : parsed.table;
        if (containsIgnoreCase(parsed.updateColumns, primaryKey)) {
            Object newId = updatedValue(parsed, boundSql, parameter, primaryKey);
            if (newId != null) {
                Map<String, Object> found = SqlSupport.queryById(connection, tableRef, primaryKey, newId);
                if (found != null) {
                    return found;
                }
            }
            // 主键变化后用未修改的原始列定位新行；都失败时至少用新主键合成更新行，
            // 避免整条事件被静默丢弃。
            Map<String, Object> locator = new LinkedHashMap<String, Object>(original);
            for (String column : parsed.updateColumns) {
                removeIgnoreCase(locator, column);
            }
            if (!locator.isEmpty()) {
                Map<String, Object> found = SqlSupport.queryByRow(connection, tableRef, locator);
                if (found != null) {
                    return found;
                }
            }
            if (newId != null) {
                Map<String, Object> synthesized = new LinkedHashMap<String, Object>(original);
                putIgnoreCase(synthesized, primaryKey, newId);
                return synthesized;
            }
            return null;
        }
        Object id = valueIgnoreCase(original, primaryKey);
        if (id != null) {
            return SqlSupport.queryById(connection, tableRef, primaryKey, id);
        }
        Map<String, Object> locator = new LinkedHashMap<String, Object>(original);
        for (String column : parsed.updateColumns) {
            removeIgnoreCase(locator, column);
        }
        return SqlSupport.queryByRow(connection, tableRef, locator);
    }

    private Object updatedValue(SqlSupport.ParsedSql parsed, BoundSql boundSql,
                                Object parameter, String column) {
        String key = column.toLowerCase(Locale.ROOT);
        Integer offset = parsed.updateColumnParamOffsets.get(key);
        if (offset != null) {
            if (boundSql != null) {
                List<org.apache.ibatis.mapping.ParameterMapping> mappings = boundSql.getParameterMappings();
                if (offset.intValue() >= 0 && offset.intValue() < mappings.size()) {
                    return SqlSupport.resolve(parameter, mappings.get(offset.intValue()).getProperty(), boundSql);
                }
            }
        }
        return parsed.updateColumnLiterals.get(key);
    }

    private void putIgnoreCase(Map<String, Object> map, String column, Object value) {
        removeIgnoreCase(map, column);
        map.put(column, value);
    }

    private boolean containsIgnoreCase(List<String> columns, String column) {
        if (column == null) {
            return false;
        }
        for (String candidate : columns) {
            if (candidate != null && candidate.equalsIgnoreCase(column)) {
                return true;
            }
        }
        return false;
    }

    private Object valueIgnoreCase(Map<String, Object> row, String column) {
        if (row == null || column == null) {
            return null;
        }
        if (row.containsKey(column)) {
            return row.get(column);
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(column)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private void removeIgnoreCase(Map<String, Object> map, String column) {
        if (column == null) {
            return;
        }
        map.remove(column);
        List<String> matched = new ArrayList<String>();
        for (String key : map.keySet()) {
            if (key != null && key.equalsIgnoreCase(column)) {
                matched.add(key);
            }
        }
        for (String key : matched) {
            map.remove(key);
        }
    }

    private Map<String, Object> changedColumns(String table, Map<String, Object> original,
                                               Map<String, Object> updated, DbPlan plan) {
        Map<String, Object> changed = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> entry : original.entrySet()) {
            String column = entry.getKey();
            DbValueComparator comparator = comparators.get(table, column);
            if (comparator == null) {
                Object now = valueIgnoreCase(updated, column);
                if (!DbValueComparators.defaultEquals(entry.getValue(), now)) {
                    changed.put(column, now);
                }
                continue;
            }
            Set<String> fields;
            try {
                fields = comparator.compare(new DbValueContext(
                        table, column, original, updated, plan.getTableConfig()));
            } catch (RuntimeException e) {
                log.warn("db value comparator failed, table={}, column={}", table, column, e);
                fields = Collections.singleton(column);
            }
            if (fields == null || fields.isEmpty()) {
                continue;
            }
            for (String field : fields) {
                if (field == null || field.trim().isEmpty()) {
                    continue;
                }
                if (!containsIgnoreCase(updated, field)) {
                    log.warn("db value comparator returned unknown column, table={}, column={}, field={}",
                            table, column, field);
                    continue;
                }
                changed.put(field, valueIgnoreCase(updated, field));
            }
        }
        return changed;
    }

    private boolean containsIgnoreCase(Map<String, Object> row, String column) {
        if (row.containsKey(column)) {
            return true;
        }
        for (String key : row.keySet()) {
            if (key != null && key.equalsIgnoreCase(column)) {
                return true;
            }
        }
        return false;
    }

    private boolean isBatchExecutor(Object executor) {
        Object current = executor;
        for (int i = 0; i < 5 && current != null; i++) {
            if (current instanceof org.apache.ibatis.executor.BatchExecutor) {
                return true;
            }
            if (current.getClass().getName().endsWith("BatchExecutor")) {
                return true;
            }
            Object next = unwrap(current);
            if (next == null || next == current) {
                return false;
            }
            current = next;
        }
        return false;
    }

    /** 拆开 MyBatis Plugin 生成的 JDK 代理，取出真实执行器。 */
    private Object unwrap(Object object) {
        if (java.lang.reflect.Proxy.isProxyClass(object.getClass())) {
            java.lang.reflect.InvocationHandler handler =
                    java.lang.reflect.Proxy.getInvocationHandler(object);
            Object target = readField(handler, "target");
            if (target != null) {
                return target;
            }
            Object delegate = readField(handler, "delegate");
            if (delegate != null) {
                return delegate;
            }
            return null;
        }
        return readField(object, "delegate");
    }

    private Object readField(Object object, String name) {
        try {
            return org.apache.ibatis.reflection.SystemMetaObject.forObject(object).getValue(name);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    @Override
    public void setProperties(Properties properties) { }
}
