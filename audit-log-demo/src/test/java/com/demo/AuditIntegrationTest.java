package com.demo;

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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditIntegrationTest {
    private static ConfigurableApplicationContext context;
    private static UserService userService;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void start() {
        context = new SpringApplicationBuilder(DemoApplication.class)
                .web(WebApplicationType.NONE)
                .run();
        userService = context.getBean(UserService.class);
        jdbc = context.getBean(JdbcTemplate.class);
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

    @Test
    void updateWritesAuditLogWithRenderedContentAndDbDiff() {
        userService.updateName(1L, "李四");

        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
        assertEquals(1, count);

        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM audit_log");
        assertEquals("user.update", log.get("item_code"));
        assertEquals("user", log.get("module"));
        assertEquals("SUCCESS", log.get("status"));
        assertEquals("", log.get("tenant_id"));

        Map<String, Object> extra = jdbc.queryForMap("SELECT * FROM audit_log_extra WHERE event_id = ?",
                log.get("event_id"));
        assertEquals("更新用户", extra.get("title"));
        assertEquals("用户：李四", extra.get("content"));
        String contentJson = String.valueOf(extra.get("content_json"));
        assertTrue(contentJson.contains("\"dbLog\""), contentJson);
        assertTrue(contentJson.contains("138****8000"), contentJson);
        assertTrue(contentJson.contains("李四"), contentJson);
        assertNotNull(userService.find(1L).get("name"));
        assertEquals("李四", userService.find(1L).get("name"));
    }

    @Test
    void insertAndDeleteAreCapturedAsRows() {
        userService.create(2L, "王五", "13900139000");
        userService.delete(2L);

        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
        assertEquals(2, count);

        Map<String, Object> insertLog = jdbc.queryForMap(
                "SELECT e.content_json FROM audit_log l JOIN audit_log_extra e ON e.event_id = l.event_id "
                        + "WHERE l.item_code = 'user.create'");
        String insertJson = String.valueOf(insertLog.get("content_json"));
        assertTrue(insertJson.contains("王五"), insertJson);

        Map<String, Object> deleteLog = jdbc.queryForMap(
                "SELECT e.content_json FROM audit_log l JOIN audit_log_extra e ON e.event_id = l.event_id "
                        + "WHERE l.item_code = 'user.delete'");
        String deleteJson = String.valueOf(deleteLog.get("content_json"));
        assertTrue(deleteJson.contains("王五"), deleteJson);
        assertTrue(deleteJson.contains("139****9000"), deleteJson);
    }
}
