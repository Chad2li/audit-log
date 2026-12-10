package io.github.chad2li.audit.intercept.mybatis;

import io.github.chad2li.audit.core.spi.DbChanges;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Plugin;
import org.apache.ibatis.plugin.Signature;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

@Intercepts({@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class})})
public class MybatisDbChangeInterceptor implements Interceptor {
    private static final int MAX_ROWS = 100;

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
        List<Map<String, Object>> originals = new ArrayList<Map<String, Object>>();
        if (type == SqlCommandType.UPDATE || type == SqlCommandType.DELETE) {
            try {
                Executor executor = (Executor) invocation.getTarget();
                Connection connection = executor.getTransaction().getConnection();
                originals = SqlSupport.query(connection, parsed.table, parsed.where, boundSql, parameter, MAX_ROWS);
            } catch (Exception e) {
                DbChangeScope.skip(parsed.table, e.getMessage());
                return invocation.proceed();
            }
            if (originals.isEmpty()) {
                return invocation.proceed();
            }
        }

        Object result = invocation.proceed();
        try {
            Executor executor = (Executor) invocation.getTarget();
            Connection connection = executor.getTransaction().getConnection();
            if (type == SqlCommandType.INSERT) {
                Map<String, Object> inserted = new LinkedHashMap<String, Object>();
                java.util.List<org.apache.ibatis.mapping.ParameterMapping> mappings = boundSql.getParameterMappings();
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
            } else if (type == SqlCommandType.DELETE) {
                for (Map<String, Object> original : originals) {
                    DbChanges.RowDiff diff = new DbChanges.RowDiff();
                    diff.setOriginal(original);
                    diff.setUpdate(null);
                    DbChangeScope.record(parsed.table, diff);
                }
            } else if (type == SqlCommandType.UPDATE) {
                for (Map<String, Object> original : originals) {
                    Object id = original.get("id");
                    Map<String, Object> updated;
                    if (id != null) {
                        updated = SqlSupport.queryById(connection, parsed.table, id);
                    } else {
                        Map<String, Object> locator = new LinkedHashMap<String, Object>(original);
                        for (String column : parsed.updateColumns) {
                            locator.remove(column);
                        }
                        updated = SqlSupport.queryByRow(connection, parsed.table, locator);
                    }
                    if (updated == null) {
                        DbChangeScope.skip(parsed.table, "updated row not found");
                        continue;
                    }
                    Map<String, Object> changed = new LinkedHashMap<String, Object>();
                    for (Map.Entry<String, Object> entry : original.entrySet()) {
                        Object now = updated.get(entry.getKey());
                        if (!equalsValue(entry.getValue(), now)) {
                            changed.put(entry.getKey(), now);
                        }
                    }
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

    private boolean equalsValue(Object a, Object b) {
        if (a == null) { return b == null; }
        if (a instanceof Number && b instanceof Number) {
            return new java.math.BigDecimal(String.valueOf(a)).compareTo(new java.math.BigDecimal(String.valueOf(b))) == 0;
        }
        return a.equals(b);
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    @Override
    public void setProperties(Properties properties) { }
}
