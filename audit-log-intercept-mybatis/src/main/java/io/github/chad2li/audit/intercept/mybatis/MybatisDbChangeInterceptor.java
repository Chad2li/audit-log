package io.github.chad2li.audit.intercept.mybatis;

import io.github.chad2li.audit.core.spi.DbChanges;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

@Intercepts({@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class})})
public class MybatisDbChangeInterceptor implements Interceptor {
    private static final Logger log = LoggerFactory.getLogger(MybatisDbChangeInterceptor.class);

    private final DbValueComparatorRegistry comparators;

    public MybatisDbChangeInterceptor() {
        this(new DbValueComparatorRegistry());
    }

    public MybatisDbChangeInterceptor(DbValueComparatorRegistry comparators) {
        this.comparators = comparators == null
                ? new DbValueComparatorRegistry() : comparators;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        Object[] args = invocation.getArgs();
        MappedStatement ms = args.length > 0 ? (MappedStatement) args[0] : null;
        Object parameter = args.length > 1 ? args[1] : null;
        if (ms == null) {
            return invocation.proceed();
        }
        BoundSql boundSql = ms.getBoundSql(parameter);
        SqlSupport.ParsedSql parsed = SqlSupport.parse(boundSql.getSql());
        if (parsed.table == null || !DbChangeScope.allows(parsed.table)) {
            return invocation.proceed();
        }
        if (isBatchExecutor(invocation.getTarget())) {
            DbChangeScope.skip(parsed.table, "batch executor delays statements; use SIMPLE/REUSE executor for dbLog");
            return invocation.proceed();
        }
        SqlCommandType type = ms.getSqlCommandType();
        DbLogTableConfig tableConfig = DbChangeScope.options(parsed.table);
        List<Map<String, Object>> originals = new ArrayList<Map<String, Object>>();
        boolean truncated = false;
        int truncatedRowCount = 0;
        if (type == SqlCommandType.UPDATE || type == SqlCommandType.DELETE) {
            try {
                Executor executor = (Executor) invocation.getTarget();
                Connection connection = executor.getTransaction().getConnection();
                originals = SqlSupport.query(connection, parsed.table, parsed.where, boundSql, parameter,
                        tableConfig.getMaxRows());
                if (originals.size() > tableConfig.getMaxRows()) {
                    truncated = true;
                    try {
                        truncatedRowCount = SqlSupport.count(connection, parsed.table, parsed.where,
                                boundSql, parameter);
                    } catch (Exception e) {
                        truncatedRowCount = originals.size();
                    }
                    originals = new ArrayList<Map<String, Object>>();
                }
            } catch (Exception e) {
                DbChangeScope.skip(parsed.table, e.getMessage());
                return invocation.proceed();
            }
            if (originals.isEmpty() && !truncated) {
                return invocation.proceed();
            }
        }

        Object result = invocation.proceed();
        try {
            Executor executor = (Executor) invocation.getTarget();
            Connection connection = executor.getTransaction().getConnection();
            if (truncated) {
                DbChangeScope.truncated(parsed.table, truncatedRowCount);
            } else if (type == SqlCommandType.INSERT) {
                recordInsert(parsed, parameter, boundSql);
            } else if (type == SqlCommandType.DELETE) {
                for (Map<String, Object> original : originals) {
                    DbChanges.RowDiff diff = new DbChanges.RowDiff();
                    diff.setOriginal(original);
                    diff.setUpdate(null);
                    DbChangeScope.record(parsed.table, diff);
                }
            } else if (type == SqlCommandType.UPDATE) {
                for (Map<String, Object> original : originals) {
                    Map<String, Object> updated = queryUpdated(connection, parsed, original, tableConfig);
                    if (updated == null) {
                        DbChangeScope.skip(parsed.table, "updated row not found");
                        continue;
                    }
                    Map<String, Object> changed = changedColumns(parsed.table, original, updated);
                    if (!changed.isEmpty()) {
                        DbChanges.RowDiff diff = new DbChanges.RowDiff();
                        diff.setOriginal(original);
                        diff.setUpdate(changed);
                        DbChangeScope.record(parsed.table, diff);
                    }
                }
            }
        } catch (Exception e) {
            DbChangeScope.skip(parsed.table, e.getMessage());
        }
        return result;
    }

    private void recordInsert(SqlSupport.ParsedSql parsed, Object parameter, BoundSql boundSql) {
        Map<String, Object> inserted = new LinkedHashMap<String, Object>();
        List<org.apache.ibatis.mapping.ParameterMapping> mappings = boundSql.getParameterMappings();
        if (!parsed.insertColumns.isEmpty() && parsed.insertColumns.size() == mappings.size()) {
            for (int i = 0; i < parsed.insertColumns.size(); i++) {
                inserted.put(parsed.insertColumns.get(i),
                        SqlSupport.resolve(parameter, mappings.get(i).getProperty(), boundSql));
            }
        } else {
            for (String column : parsed.insertColumns) {
                inserted.put(column, SqlSupport.resolve(parameter, column, boundSql));
            }
        }
        if (!inserted.isEmpty()) {
            DbChanges.RowDiff diff = new DbChanges.RowDiff();
            diff.setOriginal(null);
            diff.setUpdate(inserted);
            DbChangeScope.record(parsed.table, diff);
        }
    }

    private Map<String, Object> queryUpdated(Connection connection, SqlSupport.ParsedSql parsed,
                                             Map<String, Object> original, DbLogTableConfig tableConfig) {
        String primaryKey = tableConfig.getPrimaryKey();
        Object id = original.get(primaryKey);
        if (id != null) {
            return SqlSupport.queryById(connection, parsed.table, primaryKey, id);
        }
        Map<String, Object> locator = new LinkedHashMap<String, Object>(original);
        for (String column : parsed.updateColumns) {
            locator.remove(column);
        }
        return SqlSupport.queryByRow(connection, parsed.table, locator);
    }

    private Map<String, Object> changedColumns(String table, Map<String, Object> original,
                                               Map<String, Object> updated) {
        Map<String, Object> changed = new LinkedHashMap<String, Object>();
        Set<String> handled = new HashSet<String>();
        DbLogTableConfig tableConfig = DbChangeScope.options(table);
        for (Map.Entry<String, Object> entry : original.entrySet()) {
            String column = entry.getKey();
            if (handled.contains(column)) {
                continue;
            }
            DbValueComparator comparator = comparators.get(table, column);
            if (comparator == null) {
                Object now = updated.get(column);
                if (!DbValueComparators.defaultEquals(entry.getValue(), now)) {
                    changed.put(column, now);
                }
                continue;
            }
            Set<String> fields;
            try {
                fields = comparator.compare(new DbValueContext(
                        table, column, original, updated, DbChangeScope.currentMethod(), tableConfig));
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
                if (!updated.containsKey(field)) {
                    log.warn("db value comparator returned unknown column, table={}, column={}, field={}",
                            table, column, field);
                    continue;
                }
                changed.put(field, updated.get(field));
                handled.add(field);
            }
        }
        return changed;
    }

    private boolean isBatchExecutor(Object executor) {
        Object current = executor;
        for (int i = 0; i < 3 && current != null; i++) {
            if (current instanceof org.apache.ibatis.executor.BatchExecutor) {
                return true;
            }
            if (current.getClass().getName().endsWith("BatchExecutor")) {
                return true;
            }
            try {
                current = org.apache.ibatis.reflection.SystemMetaObject.forObject(current).getValue("delegate");
            } catch (RuntimeException e) {
                return false;
            }
        }
        return false;
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    @Override
    public void setProperties(Properties properties) { }
}
