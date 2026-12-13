package io.github.chad2li.audit.intercept.mybatis;

import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.delete.Delete;
import net.sf.jsqlparser.statement.insert.Insert;
import net.sf.jsqlparser.statement.update.Update;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.reflection.MetaObject;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class SqlSupport {
    private SqlSupport() { }

    static final class ParsedSql {
        String table;
        String where;
        int whereParamOffset;
        int whereParamCount;
        boolean insertValues;
        List<String> insertColumns = new ArrayList<String>();
        List<String> updateColumns = new ArrayList<String>();
    }

    static ParsedSql parse(String sql) {
        ParsedSql parsed = new ParsedSql();
        try {
            Statement statement = CCJSqlParserUtil.parse(sql);
            if (statement instanceof Update) {
                Update update = (Update) statement;
                parsed.table = update.getTable() == null ? null : update.getTable().getName();
                parsed.where = update.getWhere() == null ? null : update.getWhere().toString();
                if (update.getColumns() != null) {
                    for (Column column : update.getColumns()) {
                        parsed.updateColumns.add(column.getColumnName());
                    }
                }
                int offset = countPlaceholders(String.valueOf(update.getJoins()));
                if (update.getUpdateSets() != null) {
                    for (net.sf.jsqlparser.statement.update.UpdateSet set : update.getUpdateSets()) {
                        offset += countPlaceholders(String.valueOf(set.getExpressions()));
                    }
                }
                parsed.whereParamOffset = offset;
            } else if (statement instanceof Delete) {
                Delete delete = (Delete) statement;
                parsed.table = delete.getTable() == null ? null : delete.getTable().getName();
                parsed.where = delete.getWhere() == null ? null : delete.getWhere().toString();
                parsed.whereParamOffset = countPlaceholders(String.valueOf(delete.getJoins()));
            } else if (statement instanceof Insert) {
                Insert insert = (Insert) statement;
                parsed.table = insert.getTable() == null ? null : insert.getTable().getName();
                parsed.insertValues = insert.getItemsList() != null;
                if (insert.getColumns() != null) {
                    for (Column column : insert.getColumns()) {
                        parsed.insertColumns.add(column.getColumnName());
                    }
                }
            }
            parsed.whereParamCount = countPlaceholders(parsed.where);
        } catch (Exception e) {
            parsed.table = null;
        }
        return parsed;
    }

    /** 统计 SQL 片段中的占位符个数，忽略单/双引号字符串字面量里的 ?。 */
    static int countPlaceholders(String fragment) {
        if (fragment == null) {
            return 0;
        }
        int count = 0;
        char quote = 0;
        for (int i = 0; i < fragment.length(); i++) {
            char c = fragment.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '?') {
                count++;
            }
        }
        return count;
    }

    static List<Map<String, Object>> query(Connection connection, ParsedSql parsed,
                                           BoundSql boundSql, Object parameter, int maxRows) {
        String where = parsed.where;
        String sql = "SELECT * FROM " + parsed.table
                + (where == null || where.trim().isEmpty() ? "" : " WHERE " + where);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        int fetch = maxRows == Integer.MAX_VALUE ? Integer.MAX_VALUE : maxRows + 1;
        try {
            PreparedStatement ps = connection.prepareStatement(sql);
            try {
                // 让驱动在读取层限制行数，避免大结果集被整体物化到内存
                ps.setMaxRows(fetch);
                bindWhere(ps, boundSql, parameter, parsed);
                ResultSet rs = ps.executeQuery();
                try {
                    while (rs.next() && rows.size() < fetch) {
                        rows.add(row(rs));
                    }
                } finally {
                    rs.close();
                }
            } finally {
                ps.close();
            }
        } catch (Exception e) {
            throw new IllegalStateException("query original row failed: " + sql, e);
        }
        return rows;
    }

    static int count(Connection connection, ParsedSql parsed, BoundSql boundSql, Object parameter) {
        String where = parsed.where;
        String sql = "SELECT COUNT(*) FROM " + parsed.table
                + (where == null || where.trim().isEmpty() ? "" : " WHERE " + where);
        try {
            PreparedStatement ps = connection.prepareStatement(sql);
            try {
                bindWhere(ps, boundSql, parameter, parsed);
                ResultSet rs = ps.executeQuery();
                try {
                    return rs.next() ? rs.getInt(1) : 0;
                } finally {
                    rs.close();
                }
            } finally {
                ps.close();
            }
        } catch (Exception e) {
            throw new IllegalStateException("count original rows failed: " + sql, e);
        }
    }

    static Map<String, Object> queryById(Connection connection, String table, String primaryKey, Object id) {
        String column = quoteIdentifier(connection, primaryKey);
        if (column == null) {
            throw new IllegalArgumentException("invalid primary key: " + primaryKey);
        }
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        try {
            PreparedStatement ps = connection.prepareStatement(
                    "SELECT * FROM " + table + " WHERE " + column + " = ?");
            try {
                ps.setObject(1, id);
                ResultSet rs = ps.executeQuery();
                try {
                    if (rs.next()) {
                        rows.add(row(rs));
                    }
                } finally {
                    rs.close();
                }
            } finally {
                ps.close();
            }
        } catch (Exception e) {
            throw new IllegalStateException("query updated row failed: " + table, e);
        }
        return rows.isEmpty() ? null : rows.get(0);
    }

    static Map<String, Object> queryByRow(Connection connection, String table, Map<String, Object> row) {
        if (row == null || row.isEmpty()) {
            return null;
        }
        StringBuilder where = new StringBuilder();
        List<Object> values = new ArrayList<Object>();
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            String column = quoteIdentifier(connection, entry.getKey());
            if (column == null) {
                throw new IllegalArgumentException("invalid column: " + entry.getKey());
            }
            if (where.length() > 0) {
                where.append(" AND ");
            }
            if (entry.getValue() == null) {
                where.append(column).append(" IS NULL");
            } else {
                where.append(column).append(" = ?");
                values.add(entry.getValue());
            }
        }
        try {
            PreparedStatement ps = connection.prepareStatement(
                    "SELECT * FROM " + table + " WHERE " + where);
            try {
                for (int i = 0; i < values.size(); i++) {
                    ps.setObject(i + 1, values.get(i));
                }
                ResultSet rs = ps.executeQuery();
                try {
                    return rs.next() ? row(rs) : null;
                } finally {
                    rs.close();
                }
            } finally {
                ps.close();
            }
        } catch (Exception e) {
            throw new IllegalStateException("query updated row failed: " + table, e);
        }
    }

    /**
     * 按数据库的标识符引用符（MySQL 为反引号）引用列名，支持保留字和包含
     * 连字符等特殊字符的列名。无法安全引用时返回 {@code null}，绝不回退为
     * 其他列名。
     */
    static String quoteIdentifier(Connection connection, String name) {
        if (name == null || name.isEmpty()) {
            return null;
        }
        String quote = "";
        try {
            String value = connection.getMetaData().getIdentifierQuoteString();
            if (value != null) {
                quote = value.trim();
            }
        } catch (Exception ignored) {
            // fall through to plain identifier handling
        }
        if (quote.isEmpty()) {
            return isPlainIdentifier(name) ? name : null;
        }
        if (name.contains(quote)) {
            return null;
        }
        return quote + name + quote;
    }

    static boolean isPlainIdentifier(String name) {
        return name != null && name.matches("[A-Za-z_][A-Za-z0-9_]*");
    }

    static void bindWhere(PreparedStatement ps, BoundSql boundSql, Object parameter, ParsedSql parsed)
            throws Exception {
        int placeholders = parsed.whereParamCount;
        if (placeholders == 0) {
            return;
        }
        List<ParameterMapping> mappings = boundSql.getParameterMappings();
        int start = parsed.whereParamOffset;
        if (start < 0 || start + placeholders > mappings.size()) {
            throw new IllegalStateException("cannot locate WHERE parameters, offset=" + start
                    + ", placeholders=" + placeholders + ", mappings=" + mappings.size());
        }
        for (int i = 0; i < placeholders; i++) {
            ps.setObject(i + 1, resolve(parameter, mappings.get(start + i).getProperty(), boundSql));
        }
    }

    static Object resolve(Object parameter, String property, BoundSql boundSql) {
        if (boundSql != null && boundSql.hasAdditionalParameter(property)) {
            return boundSql.getAdditionalParameter(property);
        }
        if (parameter == null) {
            return null;
        }
        if (parameter instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) parameter;
            return map.containsKey(property) ? map.get(property) : null;
        }
        try {
            MetaObject meta = org.apache.ibatis.reflection.SystemMetaObject.forObject(parameter);
            return meta.getValue(property);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Map<String, Object> row(ResultSet rs) throws Exception {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        ResultSetMetaData meta = rs.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            row.put(meta.getColumnLabel(i), rs.getObject(i));
        }
        return row;
    }
}
