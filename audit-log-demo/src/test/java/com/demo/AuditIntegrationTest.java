package com.demo;

import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 纯 DB 场景集成测试：业务方法无审计注解，规则全部来自 audit_item/audit_rule 配置表。
 */
class AuditIntegrationTest {
    private static ConfigurableApplicationContext context;
    private static UserService userService;
    private static JdbcTemplate jdbc;
    private static SnapshotManager snapshots;

    @BeforeAll
    static void start() {
        context = new SpringApplicationBuilder(DemoApplication.class)
                .web(WebApplicationType.NONE)
                .run("--audit.config.db-enabled=true");
        userService = context.getBean(UserService.class);
        jdbc = context.getBean(JdbcTemplate.class);
        snapshots = context.getBean(SnapshotManager.class);
        jdbc.update("INSERT INTO audit_item(id, tenant_id, priority, item_code, module, title_spel, "
                        + "content_spel, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                100L, "", 10, "user.change", "user", "'用户变更'",
                "'用户：' + (#collect['update']['name'] ?: #collect['original']['name'])", 1, 1, 0);
        jdbc.update("INSERT INTO audit_rule(id, tenant_id, rule_code, item_id, priority, target_type, "
                        + "condition_json, collect_json, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                200L, "", "user-table-change", 100L, 10, "DB",
                "{\"table\":\"t_user\",\"operations\":[\"INSERT\",\"UPDATE\",\"DELETE\"]}",
                "{\"includeColumns\":[\"id\",\"name\",\"phone\",\"phone_cipher\",\"phone_iv\"],"
                        + "\"primaryKey\":\"id\",\"targetKeys\":[\"id\",\"name\"]}", 1, 1, 0);
        snapshots.refresh();
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
    }

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM audit_log_extra");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM t_user");
        jdbc.update("INSERT INTO t_user(id, name, phone) VALUES (1, '张三', '13800138000')");
    }

    private int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
    }

    @Test
    void updateWritesDbEventWithOriginalDiffAndTargetKeys() {
        userService.updateName(1L, "李四");

        assertEquals(1, count());
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM audit_log");
        assertEquals("user.change", log.get("item_code"));
        assertEquals("user-table-change", log.get("rule_code"));
        assertEquals("user", log.get("module"));
        assertEquals("DB", log.get("target_type"));
        assertEquals("SUCCESS", log.get("status"));
        assertEquals("用户变更", log.get("title"));
        assertEquals("用户：李四", log.get("content"));
        assertEquals("{\"id\":1,\"name\":\"李四\"}", log.get("target_key_json"));

        Map<String, Object> extra = jdbc.queryForMap("SELECT * FROM audit_log_extra WHERE event_id = ?",
                log.get("event_id"));
        assertEquals(2, ((Number) extra.get("content_schema_version")).intValue());
        String contentJson = String.valueOf(extra.get("content_json"));
        assertTrue(contentJson.contains("\"table\":\"t_user\""), contentJson);
        assertTrue(contentJson.contains("\"operation\":\"UPDATE\""), contentJson);
        assertTrue(contentJson.contains("\"original\""), contentJson);
        assertTrue(contentJson.contains("\"update\""), contentJson);
        assertTrue(contentJson.contains("张三"), contentJson);
        assertTrue(contentJson.contains("李四"), contentJson);
        assertEquals("李四", userService.find(1L).get("name"));
    }

    @Test
    void insertAndDeleteAreCapturedAsDbRows() {
        userService.create(2L, "王五", "13900139000");
        userService.delete(2L);

        assertEquals(2, count());

        Map<String, Object> insertLog = jdbc.queryForMap(
                "SELECT e.content_json FROM audit_log l JOIN audit_log_extra e ON e.event_id = l.event_id "
                        + "WHERE l.item_code = 'user.change' AND e.content_json LIKE '%王五%' "
                        + "AND e.content_json LIKE '%INSERT%'");
        String insertJson = String.valueOf(insertLog.get("content_json"));
        assertTrue(insertJson.contains("\"operation\":\"INSERT\""), insertJson);
        assertTrue(insertJson.contains("王五"), insertJson);
        assertTrue(insertJson.contains("13900139000"), insertJson);

        Map<String, Object> deleteLog = jdbc.queryForMap(
                "SELECT e.content_json FROM audit_log l JOIN audit_log_extra e ON e.event_id = l.event_id "
                        + "WHERE l.item_code = 'user.change' AND l.content LIKE '%王五%' "
                        + "AND e.content_json LIKE '%DELETE%'");
        String deleteJson = String.valueOf(deleteLog.get("content_json"));
        assertTrue(deleteJson.contains("\"operation\":\"DELETE\""), deleteJson);
        assertTrue(deleteJson.contains("王五"), deleteJson);
        assertTrue(deleteJson.contains("13900139000"), deleteJson);
    }

    @Test
    void updateWithoutColumnChangeWritesNothing() {
        userService.updateName(1L, "张三");
        assertEquals(0, count());
    }

    @Test
    void reencryptingSamePhoneWritesNothing() {
        String iv = DemoPhoneCodec.newIv();
        jdbc.update("UPDATE t_user SET phone_cipher = ?, phone_iv = ? WHERE id = 1",
                DemoPhoneCodec.encrypt("13800138000", iv), iv);

        userService.reencryptPhone(1L, "13800138000");

        assertEquals(0, count());
    }

    @Test
    void reencryptingDifferentPhoneRecordsOnlyCipherColumn() {
        String iv = DemoPhoneCodec.newIv();
        jdbc.update("UPDATE t_user SET phone_cipher = ?, phone_iv = ? WHERE id = 1",
                DemoPhoneCodec.encrypt("13800138000", iv), iv);

        userService.reencryptPhone(1L, "13900139000");

        assertEquals(1, count());
        String json = String.valueOf(jdbc.queryForMap(
                "SELECT content_json FROM audit_log_extra").get("content_json"));
        assertNotNull(json);
        assertTrue(json.contains("\"update\":{\"phone_cipher\":"), json);
        assertFalse(json.contains("\"update\":{\"phone_iv\":"), json);
        assertFalse(json.contains("13900139000"), json);
    }
}
