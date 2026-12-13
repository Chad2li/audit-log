package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.DbChanges;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CollectEngineTest {
    private final CollectEngine engine = new CollectEngine(new SpelSandbox(), Collections.emptyList());

    static class User {
        private final String name;
        User(String name) { this.name = name; }
        public String getName() { return name; }
    }

    @Test
    void expandsDottedPathsAndKeepsDbLog() {
        DbChanges changes = new DbChanges();
        Map<String, Object> original = new LinkedHashMap<String, Object>();
        original.put("id", 1);
        original.put("name", "张三");
        Map<String, Object> update = new LinkedHashMap<String, Object>();
        update.put("name", "张三2");
        DbChanges.RowDiff row = new DbChanges.RowDiff();
        row.setOriginal(original);
        row.setUpdate(update);
        changes.addRow("t_user", row);

        CollectContext context = new CollectContext();
        context.setArgs(new Object[]{new User("张三")});
        context.setDbChanges(changes);

        Map<String, Object> result = engine.collect(
                "{\"user.name\":\"#args[0].name\",\"dbLog\":{}}", context);

        assertEquals("张三", ((Map<?, ?>) result.get("user")).get("name"));
        Map<?, ?> dbLog = (Map<?, ?>) result.get("dbLog");
        assertNotNull(dbLog.get("t_user"));
    }

    @Test
    void dbLogAppliesIncludeIgnoreAndMask() {
        DbChanges changes = new DbChanges();
        Map<String, Object> original = new LinkedHashMap<String, Object>();
        original.put("id", 1);
        original.put("name", "张三");
        original.put("phone", "13800138000");
        original.put("status", "A");
        Map<String, Object> update = new LinkedHashMap<String, Object>();
        update.put("name", "李四");
        update.put("phone", "13900139000");
        DbChanges.RowDiff row = new DbChanges.RowDiff();
        row.setOriginal(original);
        row.setUpdate(update);
        changes.addRow("t_user", row);

        CollectContext context = new CollectContext();
        context.setDbChanges(changes);
        Map<String, Object> result = engine.collect(
                "{\"dbLog\":{\"t_user\":{\"includeColumns\":[\"id\",\"name\",\"phone\"],"
                        + "\"ignoreColumns\":[\"id\"],\"maskColumns\":{\"phone\":\"PHONE\"}}}}", context);

        Map<?, ?> table = (Map<?, ?>) ((Map<?, ?>) result.get("dbLog")).get("t_user");
        Map<?, ?> filtered = (Map<?, ?>) ((java.util.List<?>) table.get("rows")).get(0);
        Map<?, ?> originalRow = (Map<?, ?>) filtered.get("original");
        assertEquals(2, originalRow.size());
        assertEquals("张三", originalRow.get("name"));
        assertEquals("138****8000", originalRow.get("phone"));
        Map<?, ?> updateRow = (Map<?, ?>) filtered.get("update");
        assertEquals("李四", updateRow.get("name"));
        assertEquals("139****9000", updateRow.get("phone"));
    }

    @Test
    void dbLogMasksUnknownColumnTypesCompletely() {
        DbChanges changes = new DbChanges();
        Map<String, Object> original = new LinkedHashMap<String, Object>();
        original.put("id_card", "110101199001011234");
        DbChanges.RowDiff row = new DbChanges.RowDiff();
        row.setOriginal(original);
        row.setUpdate(original);
        changes.addRow("t_user", row);

        CollectContext context = new CollectContext();
        context.setDbChanges(changes);
        Map<String, Object> result = engine.collect(
                "{\"dbLog\":{\"t_user\":{\"maskColumns\":{\"id_card\":\"ID_CARD\"}}}}", context);

        Map<?, ?> table = (Map<?, ?>) ((Map<?, ?>) result.get("dbLog")).get("t_user");
        Map<?, ?> filtered = (Map<?, ?>) ((java.util.List<?>) table.get("rows")).get(0);
        Map<?, ?> originalRow = (Map<?, ?>) filtered.get("original");
        assertEquals("****", originalRow.get("id_card"));
    }

    @Test
    void dbLogTruncatesTableBeyondMaxRows() {
        DbChanges changes = new DbChanges();
        for (int i = 0; i < 3; i++) {
            Map<String, Object> original = new LinkedHashMap<String, Object>();
            original.put("id", i);
            DbChanges.RowDiff row = new DbChanges.RowDiff();
            row.setOriginal(original);
            row.setUpdate(original);
            changes.addRow("t_user", row);
        }
        CollectContext context = new CollectContext();
        context.setDbChanges(changes);
        Map<String, Object> result = engine.collect(
                "{\"dbLog\":{\"t_user\":{\"maxRows\":2}}}", context);

        Map<?, ?> table = (Map<?, ?>) ((Map<?, ?>) result.get("dbLog")).get("t_user");
        assertEquals(Boolean.TRUE, table.get("truncated"));
        assertEquals(3, table.get("rowCount"));
        assertTrue(!table.containsKey("rows"));
    }

    @Test
    void dbLogRendersExplicitTruncationMarker() {
        DbChanges changes = new DbChanges();
        changes.markTruncated("t_user", 5);
        CollectContext context = new CollectContext();
        context.setDbChanges(changes);

        Map<String, Object> result = engine.collect(
                "{\"dbLog\":{\"t_user\":{\"maxRows\":2}}}", context);

        Map<?, ?> table = (Map<?, ?>) ((Map<?, ?>) result.get("dbLog")).get("t_user");
        assertEquals(Boolean.TRUE, table.get("truncated"));
        assertEquals(5, table.get("rowCount"));
        assertTrue(!table.containsKey("rows"));
    }

    @Test
    void parsesDbLogTableConfigsWithDefaultsAndOverrides() {
        Map<String, DbLogTableConfig> configs = engine.dbLogTableConfigs(
                "{\"dbLog\":{\"t_user\":{\"primaryKey\":\"uid\",\"maxRows\":2},\"t_log\":{}}}");

        assertEquals("uid", configs.get("t_user").getPrimaryKey());
        assertEquals(2, configs.get("t_user").getMaxRows());
        assertEquals("id", configs.get("t_log").getPrimaryKey());
        assertEquals(DbLogTableConfig.DEFAULT_MAX_ROWS, configs.get("t_log").getMaxRows());
    }

    @Test
    void dbLogMaxRowsIsClampedToUpperBound() {
        Map<String, DbLogTableConfig> configs = engine.dbLogTableConfigs(
                "{\"dbLog\":{\"t_log\":{\"maxRows\":100000000}}}");

        assertEquals(DbLogTableConfig.MAX_ROWS, configs.get("t_log").getMaxRows());
    }

    @Test
    void badFieldBecomesNullAndRecordsError() {
        CollectContext context = new CollectContext();
        Map<String, Object> result = engine.collect("{\"x\":\"#args[0].missing\"}", context);
        assertTrue(result.containsKey("x"));
        assertEquals(null, result.get("x"));
        assertNotNull(result.get("_meta"));
    }
}
