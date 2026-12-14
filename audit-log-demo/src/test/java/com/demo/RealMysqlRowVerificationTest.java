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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 MySQL 逐条比对验证：仅在传入 -Daudit.test.datasource.url 时运行，
 * 结束后保留 4 条确定性审计数据，供 test-script/test-mysql.sh 用 SQL 再核对。
 */
class RealMysqlRowVerificationTest {
    private static ConfigurableApplicationContext context;
    private static JdbcTemplate jdbc;
    private static UserService userService;
    private static ScenarioService scenarioService;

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
        userService = context.getBean(UserService.class);
        scenarioService = context.getBean(ScenarioService.class);
        SnapshotManager snapshots = context.getBean(SnapshotManager.class);
        jdbc.update("INSERT INTO audit_item(id, tenant_id, priority, item_code, module, title_spel, "
                        + "content_spel, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                300L, "", 10, "user.change", "user", "'用户变更'",
                "'用户：' + (#collect['update']['name'] ?: #collect['original']['name'])", 1, 1, 0);
        jdbc.update("INSERT INTO audit_rule(id, tenant_id, rule_code, item_id, priority, target_type, "
                        + "condition_json, collect_json, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                400L, "", "user-table-change", 300L, 10, "DB",
                "{\"table\":\"t_user\",\"operations\":[\"INSERT\",\"UPDATE\",\"DELETE\"]}",
                "{\"includeColumns\":[\"id\",\"name\",\"phone\"],"
                        + "\"primaryKey\":\"id\",\"targetKeys\":[\"id\",\"name\"]}", 1, 1, 0);
        snapshots.refresh();
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void verifiesEveryAuditRowOnRealMysql() {
        jdbc.update("DELETE FROM audit_log_extra");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM t_user");
        jdbc.update("INSERT INTO t_user(id, name, phone) VALUES (1, '张三', '13800138000')");

        userService.updateName(1L, "李四");
        userService.updateName(1L, "李四");
        userService.create(2L, "王五", "13900139000");
        userService.delete(2L);
        scenarioService.shape("ab");

        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class).intValue());
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT l.*, e.content_json, e.content_schema_version FROM audit_log l "
                        + "JOIN audit_log_extra e ON e.event_id = l.event_id ORDER BY l.id");

        Map<String, Object> update = rows.get(0);
        assertEquals("DB", update.get("target_type"));
        assertEquals("SUCCESS", update.get("status"));
        assertEquals("user.change", update.get("item_code"));
        assertEquals("user-table-change", update.get("rule_code"));
        assertEquals("user", update.get("module"));
        assertEquals("用户变更", update.get("title"));
        assertEquals("用户：李四", update.get("content"));
        assertEquals("{\"id\":1,\"name\":\"李四\"}", update.get("target_key_json"));
        assertEquals(2, ((Number) update.get("content_schema_version")).intValue());
        String updateJson = String.valueOf(update.get("content_json"));
        assertTrue(updateJson.contains("\"table\":\"t_user\""), updateJson);
        assertTrue(updateJson.contains("\"operation\":\"UPDATE\""), updateJson);
        assertTrue(updateJson.contains("\"original\":{\"id\":1,\"name\":\"张三\",\"phone\":\"13800138000\"}"), updateJson);
        assertTrue(updateJson.contains("\"update\":{\"name\":\"李四\"}"), updateJson);

        Map<String, Object> insert = rows.get(1);
        assertEquals("DB", insert.get("target_type"));
        assertEquals("SUCCESS", insert.get("status"));
        assertEquals("用户：王五", insert.get("content"));
        assertEquals("{\"id\":2,\"name\":\"王五\"}", insert.get("target_key_json"));
        String insertJson = String.valueOf(insert.get("content_json"));
        assertTrue(insertJson.contains("\"operation\":\"INSERT\""), insertJson);
        assertTrue(insertJson.contains("\"original\":{}"), insertJson);
        assertTrue(insertJson.contains("\"update\":{\"id\":2,\"name\":\"王五\",\"phone\":\"13900139000\"}"), insertJson);

        Map<String, Object> delete = rows.get(2);
        assertEquals("DB", delete.get("target_type"));
        assertEquals("SUCCESS", delete.get("status"));
        assertEquals("用户：王五", delete.get("content"));
        assertEquals("{\"id\":2,\"name\":\"王五\"}", delete.get("target_key_json"));
        String deleteJson = String.valueOf(delete.get("content_json"));
        assertTrue(deleteJson.contains("\"operation\":\"DELETE\""), deleteJson);
        assertTrue(deleteJson.contains("\"original\":{\"id\":2,\"name\":\"王五\",\"phone\":\"13900139000\"}"), deleteJson);
        assertTrue(deleteJson.contains("\"update\":{}"), deleteJson);

        Map<String, Object> method = rows.get(3);
        assertEquals("METHOD", method.get("target_type"));
        assertEquals("SUCCESS", method.get("status"));
        assertEquals("scenario.shape", method.get("item_code"));
        assertEquals(1, ((Number) method.get("content_schema_version")).intValue());
        assertNotNull(method.get("event_id"));
    }
}
