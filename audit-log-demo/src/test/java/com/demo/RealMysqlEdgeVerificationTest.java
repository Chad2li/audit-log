package com.demo;

import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 MySQL 边缘场景逐条验证：
 * 嵌套 @Param、表别名、主键更新、INSERT IGNORE（单行/多行部分忽略）、
 * UPDATE/DELETE 超限 rowCount（WHERE 列被修改）、condition 过滤边界。
 * 结束后保留 10 条确定性审计数据，由 test-script/test-real-mysql-edge.sh 用 SQL 再核对。
 */
class RealMysqlEdgeVerificationTest {
    private static ConfigurableApplicationContext context;
    private static JdbcTemplate jdbc;
    private static EdgeMapper mapper;
    private static SnapshotManager snapshots;

    @BeforeAll
    static void start() {
        final String mysqlUrl = System.getProperty("audit.test.datasource.url");
        Assumptions.assumeTrue(mysqlUrl != null && !mysqlUrl.trim().isEmpty(),
                "audit.test.datasource.url not set");
        List<String> args = new ArrayList<String>();
        args.add("--spring.datasource.url=" + mysqlUrl);
        args.add("--spring.datasource.driver-class-name=" + System.getProperty(
                "audit.test.datasource.driver", "com.mysql.cj.jdbc.Driver"));
        args.add("--spring.datasource.username=" + System.getProperty(
                "audit.test.datasource.username", "root"));
        args.add("--spring.datasource.password=" + System.getProperty(
                "audit.test.datasource.password", ""));
        args.add("--spring.sql.init.schema-locations=" + System.getProperty(
                "audit.test.schema", "classpath:schema-mysql.sql"));
        args.add("--audit.config.db-enabled=true");
        args.add("--audit.async=false");
        context = new SpringApplicationBuilder(DemoApplication.class)
                .web(WebApplicationType.NONE)
                .run(args.toArray(new String[0]));
        jdbc = context.getBean(JdbcTemplate.class);
        mapper = context.getBean(EdgeMapper.class);
        snapshots = context.getBean(SnapshotManager.class);
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
    }

    private void configureRule(int maxRows) {
        jdbc.update("DELETE FROM audit_rule WHERE id = ?", 410L);
        jdbc.update("DELETE FROM audit_item WHERE id = ?", 310L);
        jdbc.update("INSERT INTO audit_item(id, tenant_id, priority, item_code, module, title_spel, "
                        + "content_spel, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                310L, "", 10, "edge.change", "edge", "'边缘变更'", "'边缘事件'", 1, 3, 0);
        jdbc.update("INSERT INTO audit_rule(id, tenant_id, rule_code, item_id, priority, target_type, "
                        + "condition_json, collect_json, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                410L, "", "edge-change", 310L, 10, "DB",
                "{\"table\":\"t_user\",\"operations\":[\"INSERT\",\"UPDATE\",\"DELETE\"]}",
                "{\"includeColumns\":[\"id\",\"name\",\"phone\"],"
                        + "\"primaryKey\":\"id\",\"targetKeys\":[\"id\",\"name\"],\"maxRows\":" + maxRows + "}",
                1, 5, 0);
        snapshots.refresh();
    }

    @Test
    void verifiesEdgeRowsOnRealMysql() {
        jdbc.update("DELETE FROM audit_log_extra");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM t_user");

        // 1-4: 嵌套 @Param INSERT/UPDATE、表别名 UPDATE、主键 UPDATE
        configureRule(100);
        EdgeUserForm insert = new EdgeUserForm();
        insert.setId(10L);
        insert.setName("初始");
        insert.setPhone("13800000010");
        assertEquals(1, mapper.insertNested(insert));

        EdgeUserForm update = new EdgeUserForm();
        update.setId(10L);
        update.setName("嵌套更新");
        assertEquals(1, mapper.updateNested(update));
        assertEquals(1, mapper.updateWithAlias(10L, "别名更新"));
        assertEquals(1, mapper.updateId(10L, 11L));

        // 5: 单行 INSERT IGNORE 命中重复主键 -> 无事件
        assertEquals(0, mapper.insertIgnore(11L, "重复单行", "13900000011"));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class).intValue());

        // 6: 单行 INSERT IGNORE 成功 -> 1 条事件
        assertEquals(1, mapper.insertIgnore(12L, "忽略插入", "13800000012"));

        // 7: 多行 INSERT IGNORE 第一行重复、第二行新增 -> 只记新增行
        List<Map<String, Object>> batch = new ArrayList<Map<String, Object>>();
        Map<String, Object> duplicate = new LinkedHashMap<String, Object>();
        duplicate.put("id", 12L); duplicate.put("name", "重复批量"); duplicate.put("phone", "13900000099");
        batch.add(duplicate);
        Map<String, Object> fresh = new LinkedHashMap<String, Object>();
        fresh.put("id", 13L); fresh.put("name", "批量忽略新"); fresh.put("phone", "13800000013");
        batch.add(fresh);
        assertEquals(1, mapper.insertIgnoreBatch(batch));

        // 8-9: UPDATE 修改 WHERE 列且超限 -> rowCount 取真实受影响行数 3
        configureRule(1);
        jdbc.update("INSERT INTO t_user(id, name, phone) VALUES (20, '批量', '13800000020'),"
                + "(21, '批量', '13800000021'),(22, '批量', '13800000022')");
        assertEquals(3, mapper.updateWhereName("批量", "批量改"));

        // 10-11: DELETE 超限 -> rowCount 取真实受影响行数 3
        jdbc.update("INSERT INTO t_user(id, name, phone) VALUES (30, '待删除', '13800000030'),"
                + "(31, '待删除', '13800000031'),(32, '待删除', '13800000032')");
        assertEquals(3, mapper.deleteByName("待删除"));

        assertEquals(10, jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class).intValue());
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT l.*, e.content_json, e.content_schema_version FROM audit_log l "
                        + "JOIN audit_log_extra e ON e.event_id = l.event_id ORDER BY l.id");
        assertEquals("DB,DB,DB,DB,DB,DB,DB,DB,DB,DB",
                columnSequence(rows, "target_type"));
        assertEquals("2,2,2,2,2,2,2,2,2,2",
                columnSequence(rows, "content_schema_version"));

        Map<String, Object> nestedInsert = rows.get(0);
        assertEquals("{\"id\":10,\"name\":\"初始\"}", nestedInsert.get("target_key_json"));
        assertTrue(String.valueOf(nestedInsert.get("content_json"))
                .contains("\"update\":{\"id\":10,\"name\":\"初始\",\"phone\":\"13800000010\"}"));

        Map<String, Object> nestedUpdate = rows.get(1);
        assertEquals("{\"id\":10,\"name\":\"嵌套更新\"}", nestedUpdate.get("target_key_json"));
        String nestedJson = String.valueOf(nestedUpdate.get("content_json"));
        assertTrue(nestedJson.contains("\"original\":{\"id\":10,\"name\":\"初始\",\"phone\":\"13800000010\"}"),
                nestedJson);
        assertTrue(nestedJson.contains("\"update\":{\"name\":\"嵌套更新\"}"), nestedJson);

        Map<String, Object> aliasUpdate = rows.get(2);
        assertEquals("{\"id\":10,\"name\":\"别名更新\"}", aliasUpdate.get("target_key_json"));
        String aliasJson = String.valueOf(aliasUpdate.get("content_json"));
        assertTrue(aliasJson.contains("\"original\":{\"id\":10,\"name\":\"嵌套更新\",\"phone\":\"13800000010\"}"),
                aliasJson);
        assertTrue(aliasJson.contains("\"update\":{\"name\":\"别名更新\"}"), aliasJson);

        Map<String, Object> pkUpdate = rows.get(3);
        assertEquals("{\"id\":11,\"name\":\"别名更新\"}", pkUpdate.get("target_key_json"));
        String pkJson = String.valueOf(pkUpdate.get("content_json"));
        assertTrue(pkJson.contains("\"original\":{\"id\":10,\"name\":\"别名更新\",\"phone\":\"13800000010\"}"),
                pkJson);
        assertTrue(pkJson.contains("\"update\":{\"id\":11}"), pkJson);

        Map<String, Object> ignoreInsert = rows.get(4);
        assertEquals("{\"id\":12,\"name\":\"忽略插入\"}", ignoreInsert.get("target_key_json"));
        assertTrue(String.valueOf(ignoreInsert.get("content_json")).contains("\"operation\":\"INSERT\""));

        Map<String, Object> batchInsert = rows.get(5);
        assertEquals("{\"id\":13,\"name\":\"批量忽略新\"}", batchInsert.get("target_key_json"));
        assertTrue(String.valueOf(batchInsert.get("content_json"))
                .contains("\"update\":{\"id\":13,\"name\":\"批量忽略新\",\"phone\":\"13800000013\"}"));

        Map<String, Object> updateRow = rows.get(6);
        assertFalse(String.valueOf(updateRow.get("content_json")).contains("\"truncated\":true"));
        assertTrue(String.valueOf(updateRow.get("content_json")).contains("\"update\":{\"name\":\"批量改\"}"));
        Map<String, Object> updateOverflow = rows.get(7);
        assertOverflow(updateOverflow, "UPDATE");

        Map<String, Object> deleteRow = rows.get(8);
        String deleteJson = String.valueOf(deleteRow.get("content_json"));
        assertTrue(deleteJson.contains("\"operation\":\"DELETE\""), deleteJson);
        assertTrue(deleteJson.contains("\"update\":{}"), deleteJson);
        Map<String, Object> deleteOverflow = rows.get(9);
        assertOverflow(deleteOverflow, "DELETE");
    }

    private void assertOverflow(Map<String, Object> row, String operation) {
        String json = String.valueOf(row.get("content_json"));
        assertTrue(json.contains("\"truncated\":true"), json);
        assertTrue(json.contains("\"rowCount\":3"), json);
        assertTrue(json.contains("\"recordedRows\":1"), json);
        assertTrue(json.contains("\"operation\":\"" + operation + "\""), json);
        assertEquals("{}", row.get("target_key_json"));
    }

    private String columnSequence(List<Map<String, Object>> rows, String column) {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> row : rows) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(row.get(column));
        }
        return sb.toString();
    }
}
