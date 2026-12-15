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

import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class SqlSupport {
    private static final Pattern SUBQUERY = Pattern.compile("(?is)\\bselect\\b");

    private SqlSupport() { }

    static final class ParsedSql {
        /** 规则匹配使用的表名；带 schema 时为 schema.table。 */
        String table;
        /** 预查询/回查 FROM 使用的表引用，保留 schema 与别名。 */
        String tableRef;
        String unsafeReason;
        String where;
        int whereParamOffset;
        int whereParamCount;
        boolean insertValues;
        List<String> insertColumns = new ArrayList<String>();
        List<String> updateColumns = new ArrayList<String>();
        /** UPDATE SET 某列仅含一个占位符时，记录该占位符在参数映射中的下标（列名小写）。 */
        Map<String, Integer> updateColumnParamOffsets = new LinkedHashMap<String, Integer>();
        /** UPDATE SET 某列为简单字面量时的值（列名小写）。 */
        Map<String, Object> updateColumnLiterals = new LinkedHashMap<String, Object>();
    }

    interface StatementParser {
        Statement parse(String sql) throws Exception;
    }

    static ParsedSql parse(String sql) {
        return parse(sql, CCJSqlParserUtil::parse);
    }

    static ParsedSql parse(String sql, StatementParser parser) {
        ParsedSql parsed = new ParsedSql();
        try {
            Statement statement = parser.parse(sql);
            if (statement instanceof Update) {
                parseUpdate((Update) statement, parsed);
            } else if (statement instanceof Delete) {
                parseDelete((Delete) statement, parsed);
            } else if (statement instanceof Insert) {
                parseInsert((Insert) statement, parsed);
            } else if (statement != null && "Replace".equals(statement.getClass().getSimpleName())) {
                Object table = invoke(statement, "getTable");
                if (table != null) {
                    setTable(parsed, table);
                }
                parsed.unsafeReason = "replace";
            }
            if (parsed.where != null && SUBQUERY.matcher(parsed.where).find()) {
                markUnsafe(parsed, "subquery");
            }
            parsed.whereParamCount = countPlaceholders(parsed.where);
        } catch (Exception | LinkageError e) {
            // 解析失败（含 jsqlparser 版本不匹配导致的 NoSuchMethodError）时按未识别表处理，
            // 由拦截器放行原语句，而不是让业务写入失败
            parsed.table = null;
            parsed.tableRef = null;
            parsed.unsafeReason = "parse";
        }
        return parsed;
    }

    private static void parseUpdate(Update update, ParsedSql parsed) {
        setTable(parsed, update.getTable());
        if (isNotEmpty(update.getJoins()) || isNotEmpty(invokeNoThrow(update, "getStartJoins"))) {
            markUnsafe(parsed, "join");
        }
        if (update.getLimit() != null) {
            markUnsafe(parsed, "limit");
        }
        if (invokeNoThrow(update, "getFromItem") != null
                || invokeNoThrow(update, "getSelect") != null
                || isNotEmpty(invokeNoThrow(update, "getWithItemsList"))) {
            markUnsafe(parsed, "complex-update");
        }
        parsed.where = update.getWhere() == null ? null : update.getWhere().toString();
        int offset = countPlaceholders(String.valueOf(update.getJoins()));
        Object sets = invokeNoThrow(update, "getUpdateSets");
        boolean columnAdded = false;
        if (sets instanceof Iterable) {
            for (Object set : (Iterable<?>) sets) {
                Object cols = invokeNoThrow(set, "getColumns");
                List<String> setColumns = new ArrayList<String>();
                if (cols instanceof Iterable) {
                    for (Object col : (Iterable<?>) cols) {
                        if (col instanceof Column) {
                            String name = ((Column) col).getColumnName();
                            parsed.updateColumns.add(name);
                            setColumns.add(name);
                            columnAdded = true;
                        }
                    }
                }
                Object rawExpressions = invokeNoThrow(set, "getExpressions", "getValues");
                String expressions = expressionText(rawExpressions);
                if (SUBQUERY.matcher(expressions).find()) {
                    markUnsafe(parsed, "subquery");
                }
                offset = recordSetExpressions(parsed, setColumns, rawExpressions, offset);
            }
        }
        if (!columnAdded && update.getColumns() != null) {
            List<String> setColumns = new ArrayList<String>();
            for (Column column : update.getColumns()) {
                parsed.updateColumns.add(column.getColumnName());
                setColumns.add(column.getColumnName());
            }
            if (sets == null) {
                Object rawExpressions = invokeNoThrow(update, "getExpressions");
                String text = expressionText(rawExpressions);
                if (SUBQUERY.matcher(text).find()) {
                    markUnsafe(parsed, "subquery");
                }
                offset = recordSetExpressions(parsed, setColumns, rawExpressions, offset);
            }
        }
        if (parsed.updateColumns.isEmpty()) {
            Object exprs = invokeNoThrow(update, "getExpressions");
            String text = expressionText(exprs);
            if (SUBQUERY.matcher(text).find()) {
                markUnsafe(parsed, "subquery");
            }
            if (sets == null) {
                offset += countPlaceholders(text);
            }
        }
        parsed.whereParamOffset = offset;
    }

    private static void parseDelete(Delete delete, ParsedSql parsed) {
        setTable(parsed, delete.getTable());
        if (isNotEmpty(delete.getJoins())
                || delete.getLimit() != null
                || isNotEmpty(invokeNoThrow(delete, "getTables"))
                || isNotEmpty(invokeNoThrow(delete, "getUsingList"))
                || isNotEmpty(invokeNoThrow(delete, "getWithItemsList"))) {
            markUnsafe(parsed, "complex-delete");
        }
        parsed.where = delete.getWhere() == null ? null : delete.getWhere().toString();
        parsed.whereParamOffset = countPlaceholders(String.valueOf(delete.getJoins()));
    }

    private static void parseInsert(Insert insert, ParsedSql parsed) {
        setTable(parsed, insert.getTable());
        // 4.6 返回 List<Column>，5.x 返回 ExpressionList<Column>，返回类型变了会导致
        // 编译期绑定在换版本运行时抛 NoSuchMethodError，所以按名称反射调用
        Object columns = invokeNoThrow(insert, "getColumns");
        if (columns instanceof Iterable) {
            for (Object column : (Iterable<?>) columns) {
                if (column instanceof Column) {
                    parsed.insertColumns.add(((Column) column).getColumnName());
                }
            }
        }
        if (parsed.insertColumns.isEmpty()) {
            markUnsafe(parsed, "insert-without-columns");
        }
        Object select = invokeNoThrow(insert, "getSelect");
        // 4.6 的 VALUES 形式也会通过 getSelect() 返回 Values 对象，因此先判断
        // 是否 VALUES，再判断是否为 SELECT 形式。
        boolean values = insertValues(insert);
        boolean useSelect = !values
                && (Boolean.TRUE.equals(invokeNoThrow(insert, "isUseSelect")) || select != null);
        boolean useSet = Boolean.TRUE.equals(invokeNoThrow(insert, "isUseSet"));
        boolean duplicate = Boolean.TRUE.equals(invokeNoThrow(insert, "isUseDuplicate"));
        parsed.insertValues = values && !useSelect && !useSet;
        if (useSelect) {
            markUnsafe(parsed, "insert-select");
        } else if (useSet) {
            markUnsafe(parsed, "insert-set");
        } else if (!parsed.insertValues) {
            markUnsafe(parsed, "insert-not-values");
        }
        if (duplicate) {
            markUnsafe(parsed, "on-duplicate-key");
        }
        if (isNotEmpty(invokeNoThrow(insert, "getWithItemsList"))) {
            markUnsafe(parsed, "with");
        }
    }

    private static void markUnsafe(ParsedSql parsed, String reason) {
        if (parsed.unsafeReason == null) {
            parsed.unsafeReason = reason;
        }
    }

    private static boolean isNotEmpty(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof java.util.Collection) {
            return !((java.util.Collection<?>) value).isEmpty();
        }
        return false;
    }

    private static String expressionText(Object value) {
        if (value instanceof Iterable) {
            StringBuilder sb = new StringBuilder();
            for (Object item : (Iterable<?>) value) {
                sb.append(String.valueOf(item)).append(' ');
            }
            return sb.toString();
        }
        return String.valueOf(value);
    }

    private static void setTable(ParsedSql parsed, Object table) {
        if (table == null) {
            parsed.table = null;
            parsed.tableRef = null;
            return;
        }
        String name = stringValue(invokeNoThrow(table, "getName"));
        String schema = stringValue(invokeNoThrow(table, "getSchemaName"));
        String fullyQualified = stringValue(invokeNoThrow(table, "getFullyQualifiedName"));
        String base;
        if (fullyQualified != null && !fullyQualified.isEmpty()) {
            base = fullyQualified;
        } else if (schema != null && !schema.isEmpty() && name != null) {
            base = schema + "." + name;
        } else {
            base = name;
        }
        if (base == null) {
            parsed.table = null;
            parsed.tableRef = null;
            return;
        }
        parsed.table = base;
        Object aliasObj = invokeNoThrow(table, "getAlias");
        String alias = aliasObj == null ? null : stringValue(invokeNoThrow(aliasObj, "getName"));
        if ((alias == null || alias.trim().isEmpty()) && aliasObj != null) {
            alias = stringValue(aliasObj);
        }
        parsed.tableRef = base
                + (alias == null || alias.trim().isEmpty() ? "" : " AS " + alias.trim());
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 逐个 SET 表达式统计占位符并累计 offset；列与表达式一一对应时记录单占位符列的位置，
     * 供 UPDATE 修改主键后按新主键回查。
     */
    private static int recordSetExpressions(ParsedSql parsed, List<String> columns,
                                            Object rawExpressions, int offset) {
        List<String> expressionTexts = new ArrayList<String>();
        if (rawExpressions instanceof Iterable) {
            for (Object expression : (Iterable<?>) rawExpressions) {
                expressionTexts.add(String.valueOf(expression));
            }
        } else if (rawExpressions != null) {
            expressionTexts.add(String.valueOf(rawExpressions));
        }
        if (expressionTexts.isEmpty()) {
            return offset;
        }
        boolean aligned = columns.size() == expressionTexts.size();
        int cursor = offset;
        for (int i = 0; i < expressionTexts.size(); i++) {
            String text = expressionTexts.get(i);
            int placeholders = countPlaceholders(text);
            String column = null;
            if (aligned) {
                column = columns.get(i);
            } else if (columns.size() == 1 && expressionTexts.size() == 1) {
                column = columns.get(0);
            }
            if (column != null) {
                String key = column.toLowerCase(Locale.ROOT);
                if (placeholders == 1) {
                    parsed.updateColumnParamOffsets.put(key, cursor);
                } else if (placeholders == 0) {
                    Object literal = parseLiteral(text);
                    if (literal != null) {
                        parsed.updateColumnLiterals.put(key, literal);
                    }
                }
            }
            cursor += placeholders;
        }
        return cursor;
    }

    private static Object parseLiteral(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.matches("-?\\d+")) {
            try {
                return Long.valueOf(value);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (value.length() >= 2 && value.charAt(0) == '\'' && value.charAt(value.length() - 1) == '\'') {
            return value.substring(1, value.length() - 1).replace("''", "'");
        }
        return null;
    }

    /**
     * INSERT 是否为 VALUES 形式。4.6 提供 {@code isUseValues()}，更早的 4.x 由
     * {@code getItemsList()} 体现，5.x 改名为 {@code getValues()}；各版本方法名
     * 不一致，因此按候选顺序反射探测。
     */
    private static boolean insertValues(Insert insert) {
        if (Boolean.TRUE.equals(invokeNoThrow(insert, "isUseValues"))) {
            return true;
        }
        if (invokeNoThrow(insert, "getItemsList") != null) {
            return true;
        }
        try {
            return invoke(insert, "getValues") != null;
        } catch (Exception e) {
            return false;
        }
    }

    private static Object invokeNoThrow(Object target, String... names) {
        try {
            return invoke(target, names);
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    /**
     * 按名称反射调用目标对象上的无参方法，依次尝试候选名，都不存在时返回 {@code null}。
     * jsqlparser 4.x 与 5.x 之间部分方法被改名或换了返回类型，而返回类型属于方法描述符，
     * 编译期绑定后换版本运行会抛 {@link NoSuchMethodError}，所以这些调用不产生编译期绑定。
     */
    private static Object invoke(Object target, String... names) throws Exception {
        for (String name : names) {
            try {
                return target.getClass().getMethod(name).invoke(target);
            } catch (NoSuchMethodException e) {
                // 当前版本没有这个方法，尝试下一个候选名
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException) {
                    throw (RuntimeException) cause;
                }
                if (cause instanceof Error) {
                    throw (Error) cause;
                }
                throw e;
            }
        }
        return null;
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
                                           BoundSql boundSql, Object parameter, int limit) {
        String where = parsed.where;
        String sql = "SELECT * FROM " + targetTable(parsed)
                + (where == null || where.trim().isEmpty() ? "" : " WHERE " + where);
        List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
        int fetch = Math.max(1, limit);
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
        String sql = "SELECT COUNT(*) FROM " + targetTable(parsed)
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

    private static String targetTable(ParsedSql parsed) {
        return parsed.tableRef != null && !parsed.tableRef.isEmpty() ? parsed.tableRef : parsed.table;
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
            if (map.containsKey(property)) {
                return map.get(property);
            }
            // MyBatis @Param 的嵌套路径（如 req.id）不在 ParamMap 的直接键里，
            // 需要与 MyBatis 一样通过 MetaObject 沿属性路径解析。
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
