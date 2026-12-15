package io.github.chad2li.audit.intercept.mybatis;

import net.sf.jsqlparser.statement.Statement;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlSupportTest {

    @Test
    void parseReadsInsertValuesForm() {
        SqlSupport.ParsedSql parsed = SqlSupport.parse("INSERT INTO t_user (id, name) VALUES (?, ?)");

        assertEquals("t_user", parsed.table);
        assertTrue(parsed.insertValues);
        assertEquals(Arrays.asList("id", "name"), parsed.insertColumns);
    }

    @Test
    void parseReadsInsertSelectAsNonValuesForm() {
        SqlSupport.ParsedSql parsed = SqlSupport.parse(
                "INSERT INTO t_user (id, name) SELECT id, name FROM t_old");

        assertEquals("t_user", parsed.table);
        assertFalse(parsed.insertValues);
        assertEquals(Arrays.asList("id", "name"), parsed.insertColumns);
    }

    @Test
    void parseCountsSetClausePlaceholdersForWhereOffset() {
        SqlSupport.ParsedSql parsed = SqlSupport.parse(
                "UPDATE t_user SET name = ?, age = ? WHERE id = ?");

        assertEquals("t_user", parsed.table);
        assertEquals("id = ?", parsed.where);
        assertEquals(2, parsed.whereParamOffset);
        assertEquals(1, parsed.whereParamCount);
    }

    @Test
    void parseReadsDelete() {
        SqlSupport.ParsedSql parsed = SqlSupport.parse("DELETE FROM t_user WHERE id = ?");

        assertEquals("t_user", parsed.table);
        assertEquals("id = ?", parsed.where);
        assertEquals(0, parsed.whereParamOffset);
        assertEquals(1, parsed.whereParamCount);
    }

    @Test
    void parseYieldsNoTableWhenParserFailsWithLinkageError() {
        SqlSupport.ParsedSql parsed = SqlSupport.parse("INSERT INTO t_user (id) VALUES (?)",
                new SqlSupport.StatementParser() {
                    @Override
                    public Statement parse(String sql) {
                        throw new NoSuchMethodError("Insert.getItemsList()");
                    }
                });

        assertNull(parsed.table);
    }

    @Test
    void bindsWhereParametersAfterSetClauseWhenLimitFollows() throws Exception {
        Configuration configuration = new Configuration();
        List<ParameterMapping> mappings = Arrays.asList(
                new ParameterMapping.Builder(configuration, "name", String.class).build(),
                new ParameterMapping.Builder(configuration, "id", Long.class).build(),
                new ParameterMapping.Builder(configuration, "limit", Integer.class).build());
        Map<String, Object> parameter = new LinkedHashMap<String, Object>();
        parameter.put("name", "bob");
        parameter.put("id", 42L);
        parameter.put("limit", 1);
        String sql = "UPDATE t_user SET name = ? WHERE id = ? LIMIT ?";
        BoundSql boundSql = new BoundSql(configuration, sql, mappings, parameter);
        SqlSupport.ParsedSql parsed = SqlSupport.parse(sql);

        final Map<Integer, Object> bound = new LinkedHashMap<Integer, Object>();
        PreparedStatement ps = (PreparedStatement) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> {
                    if ("setObject".equals(method.getName())) {
                        bound.put((Integer) args[0], args[1]);
                        return null;
                    }
                    if ("toString".equals(method.getName())) {
                        return "recording";
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        SqlSupport.bindWhere(ps, boundSql, parameter, parsed);

        List<Object> values = new ArrayList<Object>(bound.values());
        assertEquals(1, values.size(), "only the WHERE placeholder should be bound");
        assertEquals(42L, values.get(0));
    }

    @Test
    void resolvesNestedPropertyOnParamMap() {
        org.apache.ibatis.binding.MapperMethod.ParamMap<Object> parameter =
                new org.apache.ibatis.binding.MapperMethod.ParamMap<Object>();
        Map<String, Object> req = new LinkedHashMap<String, Object>();
        req.put("id", 42L);
        req.put("name", "alice");
        parameter.put("req", req);
        parameter.put("param1", req);

        assertEquals(42L, SqlSupport.resolve(parameter, "req.id", null));
        assertEquals("alice", SqlSupport.resolve(parameter, "req.name", null));
        assertNull(SqlSupport.resolve(parameter, "id", null));
    }

    @Test
    void parsePreservesSchemaAndAliasForRebuiltQueries() {
        SqlSupport.ParsedSql parsed = SqlSupport.parse(
                "UPDATE otherdb.t_user u SET u.name = ? WHERE u.id = ?");

        assertEquals("otherdb.t_user", parsed.table);
        assertEquals("otherdb.t_user AS u", parsed.tableRef);
        assertEquals(1, parsed.whereParamOffset);
        assertEquals(1, parsed.whereParamCount);
        assertEquals(Arrays.asList("name"), parsed.updateColumns);
        assertEquals(Integer.valueOf(0), parsed.updateColumnParamOffsets.get("name"));
    }

    @Test
    void parseRecordsPrimaryKeySetPlaceholderOffset() {
        SqlSupport.ParsedSql parsed = SqlSupport.parse(
                "UPDATE t_user SET age = ?, id = ? WHERE id = ?");

        assertEquals(Arrays.asList("age", "id"), parsed.updateColumns);
        assertEquals(Integer.valueOf(1), parsed.updateColumnParamOffsets.get("id"));
        assertEquals(2, parsed.whereParamOffset);
        assertEquals(1, parsed.whereParamCount);
    }
}
