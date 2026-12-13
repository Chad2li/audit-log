package io.github.chad2li.audit.intercept.mybatis;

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

class SqlSupportTest {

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
}
