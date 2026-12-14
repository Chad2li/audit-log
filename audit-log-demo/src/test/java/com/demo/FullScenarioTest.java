package com.demo;

import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 2.0 全场景集成测试：METHOD 规则（注解/配置表）、DB 规则（配置表/yml）、
 * 优先级与租户、后置 condition、SpEL 采集与渲染、事务状态、业务异常、清理器、
 * yml 表规则的增删改与 maxRows 超限。
 */
class FullScenarioTest {
    private static ConfigurableApplicationContext context;
    private static UserService userService;
    private static OrderService orderService;
    private static ScenarioService scenarioService;
    private static JdbcTemplate jdbc;
    private static SnapshotManager snapshots;

    static final class ScenarioContext {
        static volatile String tenant = "";

        static AuditSubject subject() {
            AuditSubject subject = new AuditSubject();
            subject.setTenantId(tenant);
            subject.setOperatorName("测试员");
            return subject;
        }
    }

    @Configuration
    static class ScenarioConfig {
        @Bean
        @Primary
        AuditContextProvider scenarioContextProvider() {
            return new AuditContextProvider() {
                @Override public AuditSubject current() { return ScenarioContext.subject(); }
            };
        }
    }

    @BeforeAll
    static void start() throws Exception {
        SpringApplicationBuilder builder = new SpringApplicationBuilder(DemoApplication.class, ScenarioConfig.class)
                .web(WebApplicationType.NONE);
        List<String> args = new ArrayList<String>();
        args.add("--audit.async=true");
        args.add("--audit.queue-capacity=1000");
        args.add("--audit.batch-size=10");
        args.add("--audit.config.db-enabled=true");
        String mysqlUrl = System.getProperty("audit.test.datasource.url");
        if (mysqlUrl != null && !mysqlUrl.trim().isEmpty()) {
            args.add("--spring.datasource.url=" + mysqlUrl);
            args.add("--spring.datasource.driver-class-name=" + System.getProperty(
                    "audit.test.datasource.driver", "com.mysql.cj.jdbc.Driver"));
            args.add("--spring.datasource.username=" + System.getProperty(
                    "audit.test.datasource.username", "root"));
            args.add("--spring.datasource.password=" + System.getProperty(
                    "audit.test.datasource.password", ""));
            args.add("--spring.sql.init.schema-locations=" + System.getProperty(
                    "audit.test.schema", "classpath:schema-mysql.sql"));
        }
        context = builder.run(args.toArray(new String[0]));
        if (mysqlUrl != null && !mysqlUrl.trim().isEmpty()) {
            Connection connection = context.getBean(DataSource.class).getConnection();
            try {
                String product = connection.getMetaData().getDatabaseProductName();
                assertTrue(product != null
                                && product.toLowerCase(Locale.ROOT).contains("mysql"),
                        "expected MySQL integration test, but connected to " + product);
            } finally {
                connection.close();
            }
        }
        userService = context.getBean(UserService.class);
        orderService = context.getBean(OrderService.class);
        scenarioService = context.getBean(ScenarioService.class);
        jdbc = context.getBean(JdbcTemplate.class);
        snapshots = context.getBean(SnapshotManager.class);

        // 配置表 METHOD 规则：优先级压过注解规则，验证“同一 item 只产生一条”
        jdbc.update("INSERT INTO audit_item(id, tenant_id, priority, item_code, module, title_spel, "
                        + "content_spel, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                100L, "", 10, "scenario.db", "scenario", "'DB标题'", "'DB内容'", 1, 1, 0);
        jdbc.update("INSERT INTO audit_rule(id, tenant_id, rule_code, item_id, priority, target_type, "
                        + "condition_json, collect_json, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                200L, "", "db-priority", 100L, 10, "METHOD",
                "{\"classPattern\":\"com.demo.ScenarioService\",\"methodPattern\":\"priorityOnly\"}",
                "{\"note\":\"'db'\"}", 1, 1, 0);

        // 配置表租户 METHOD 规则
        jdbc.update("INSERT INTO audit_item(id, tenant_id, priority, item_code, module, enabled, revision, deleted) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                101L, "t1", 5, "scenario.tenant", "scenario", 1, 2, 0);
        jdbc.update("INSERT INTO audit_rule(id, tenant_id, rule_code, item_id, priority, target_type, "
                        + "condition_json, collect_json, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                201L, "t1", "tenant-rule", 101L, 5, "METHOD",
                "{\"classPattern\":\"com.demo.ScenarioService\",\"methodPattern\":\"tenantScoped\"}",
                "{}", 1, 2, 0);

        // 配置表 DB 规则：t_user 全量增删改，METHOD 与 DB 共生
        jdbc.update("INSERT INTO audit_item(id, tenant_id, priority, item_code, module, title_spel, "
                        + "content_spel, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                102L, "", 10, "user.change", "user", "'用户变更'",
                "'用户：' + (#collect['update']['name'] ?: #collect['original']['name'])", 1, 1, 0);
        jdbc.update("INSERT INTO audit_rule(id, tenant_id, rule_code, item_id, priority, target_type, "
                        + "condition_json, collect_json, enabled, revision, deleted) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                202L, "", "user-table-change", 102L, 10, "DB",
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
        ScenarioContext.tenant = "";
        jdbc.update("DELETE FROM audit_log_extra");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("DELETE FROM t_user");
        jdbc.update("DELETE FROM t_order");
        jdbc.update("INSERT INTO t_user(id, name, phone) VALUES (1, '张三', '13800138000')");
    }

    private int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
    }

    private Map<String, Object> latest(String itemCode) {
        return jdbc.queryForMap("SELECT l.*, e.content_json, e.content_schema_version FROM audit_log l "
                + "JOIN audit_log_extra e ON e.event_id = l.event_id WHERE l.item_code = ? "
                + "ORDER BY l.id DESC LIMIT 1", itemCode);
    }

    private void awaitCount(int expected) {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline && count() < expected) {
            sleep();
        }
        assertEquals(expected, count());
    }

    private void awaitStatus(String status) {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            Integer hits = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE status = ?", Integer.class, status);
            if (hits != null && hits > 0) {
                return;
            }
            sleep();
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE status = ?", Integer.class, status));
    }

    private void sleep() {
        try {
            Thread.sleep(50L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void highestPriorityItemProducesExactlyOneEvent() {
        scenarioService.priorityOnly();

        awaitCount(1);
        Map<String, Object> log = latest("scenario.db");
        assertEquals("scenario.db", log.get("item_code"));
        assertEquals("METHOD", log.get("target_type"));
        assertEquals("DB标题", log.get("title"));
        String collect = String.valueOf(log.get("content_json"));
        assertTrue(collect.contains("\"note\":\"db\""), collect);
        assertEquals(1, count());
    }

    @Test
    void tenantRuleOverridesDefaultAndFallsBack() {
        ScenarioContext.tenant = "t1";
        scenarioService.tenantScoped();
        awaitCount(1);
        assertEquals("scenario.tenant", latest("scenario.tenant").get("item_code"));
        assertEquals("t1", latest("scenario.tenant").get("tenant_id"));

        ScenarioContext.tenant = "";
        scenarioService.tenantScoped();
        awaitCount(2);
        assertEquals("", latest("scenario.default").get("tenant_id"));
    }

    @Test
    void postConditionFiltersEvents() {
        scenarioService.shape(null);
        sleep();
        assertEquals(0, count());

        scenarioService.shape("ab");
        awaitCount(1);
        Map<String, Object> log = latest("scenario.shape");
        assertEquals("METHOD", log.get("target_type"));
        assertEquals(1, ((Number) log.get("content_schema_version")).intValue());
    }

    @Test
    void spelCollectAndRenderProduceContent() {
        scenarioService.length("hello");

        awaitCount(1);
        Map<String, Object> log = latest("scenario.spel");
        assertEquals("in:hello", log.get("content"));
        String collect = String.valueOf(log.get("content_json"));
        assertTrue(collect.contains("\"name\":\"hello\""), collect);
        assertTrue(collect.contains("\"length\":5"), collect);
        assertTrue(collect.contains("\"nameAgain\":\"hello\""), collect);
    }

    @Test
    void configTableDbRuleCapturesRowDiffAndTargetKeys() {
        userService.updateName(1L, "李四");

        awaitCount(1);
        Map<String, Object> log = latest("user.change");
        assertEquals("DB", log.get("target_type"));
        assertEquals("SUCCESS", log.get("status"));
        assertEquals("用户变更", log.get("title"));
        assertEquals("用户：李四", log.get("content"));
        assertEquals("{\"id\":1,\"name\":\"李四\"}", log.get("target_key_json"));
        assertEquals(2, ((Number) log.get("content_schema_version")).intValue());

        String json = String.valueOf(log.get("content_json"));
        assertTrue(json.contains("\"operation\":\"UPDATE\""), json);
        assertTrue(json.contains("\"original\""), json);
        assertTrue(json.contains("\"update\""), json);
        assertTrue(json.contains("张三"), json);
        assertTrue(json.contains("李四"), json);
        assertEquals("李四", userService.find(1L).get("name"));
    }

    @Test
    void dbAndMethodEventsCoexistOnRollback() {
        PlatformTransactionManager manager = context.getBean(PlatformTransactionManager.class);
        TransactionTemplate template = new TransactionTemplate(manager);
        template.execute(status -> {
            scenarioService.rollbackUpdate(1L, "王五");
            status.setRollbackOnly();
            return null;
        });

        awaitStatus("ROLLED_BACK");
        Map<String, Object> methodLog = latest("scenario.rollback");
        assertEquals("METHOD", methodLog.get("target_type"));
        assertEquals("ROLLED_BACK", methodLog.get("status"));
        assertEquals("张三", userService.find(1L).get("name"));

        Map<String, Object> dbLog = jdbc.queryForMap(
                "SELECT * FROM audit_log WHERE item_code = 'user.change' ORDER BY id DESC LIMIT 1");
        assertEquals("DB", dbLog.get("target_type"));
        assertEquals("ROLLED_BACK", dbLog.get("status"));
    }

    @Test
    void businessExceptionIsRecordedAsFailedAndRethrown() {
        assertThrows(IllegalStateException.class, () -> scenarioService.fail());

        awaitStatus("FAILED");
        Map<String, Object> log = latest("scenario.fail");
        assertEquals("FAILED", log.get("status"));
        assertEquals("java.lang.IllegalStateException", log.get("error_type"));
        assertEquals("boom", log.get("error_msg"));
    }

    @Test
    void ymlTableRuleCapturesInsertUpdateDelete() {
        orderService.create(900L, "ORD-900", new java.math.BigDecimal("12.50"), "NEW");
        awaitCount(1);
        Map<String, Object> insert = latest("ORDER_CHANGE");
        assertEquals("DB", insert.get("target_type"));
        assertEquals("订单：ORD-900", insert.get("content"));
        assertEquals("{\"id\":900,\"order_no\":\"ORD-900\"}", insert.get("target_key_json"));
        assertTrue(String.valueOf(insert.get("content_json")).contains("\"operation\":\"INSERT\""));

        orderService.updateStatus(900L, "PAID");
        awaitCount(2);
        Map<String, Object> update = latest("ORDER_CHANGE");
        assertTrue(String.valueOf(update.get("content_json")).contains("\"operation\":\"UPDATE\""));
        assertEquals("订单：ORD-900", update.get("content"));

        orderService.delete(900L);
        awaitCount(3);
        Map<String, Object> delete = latest("ORDER_CHANGE");
        assertTrue(String.valueOf(delete.get("content_json")).contains("\"operation\":\"DELETE\""));
        assertTrue(String.valueOf(delete.get("content_json")).contains("ORD-900"));
    }

    @Test
    void ymlTableRuleKeepsMaxRowsAndWritesOverflowEvent() {
        for (int i = 0; i < 101; i++) {
            jdbc.update("INSERT INTO t_order(id, order_no, amount, status) VALUES (?, ?, ?, ?)",
                    (long) (1000 + i), "ORD-" + i, new java.math.BigDecimal("1.00"), "NEW");
        }

        orderService.updateAllStatus("PAID");

        awaitCount(101);
        Integer overflow = jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_log l JOIN audit_log_extra e ON e.event_id = l.event_id "
                        + "WHERE l.item_code = 'ORDER_CHANGE' AND e.content_json LIKE '%truncated%'",
                Integer.class);
        assertEquals(1, overflow);
        Map<String, Object> overflowJson = jdbc.queryForMap(
                "SELECT l.target_key_json, e.content_json FROM audit_log l "
                        + "JOIN audit_log_extra e ON e.event_id = l.event_id "
                        + "WHERE l.item_code = 'ORDER_CHANGE' AND e.content_json LIKE '%truncated%'");
        String json = String.valueOf(overflowJson.get("content_json"));
        assertTrue(json.contains("\"rowCount\":101"), json);
        assertTrue(json.contains("\"recordedRows\":100"), json);
        assertEquals("{}", overflowJson.get("target_key_json"));
    }

    @Test
    void cleanerRemovesExpiredRows() {
        long old = System.currentTimeMillis() - 200L * 24 * 3600 * 1000;
        jdbc.update("INSERT INTO audit_log(event_id, tenant_id, item_id, rule_id, item_code, rule_code, module, "
                        + "target_type, status, created_at) VALUES "
                        + "('old-event', '', 1, 1, 'old', 'old', 'demo', 'METHOD', 'SUCCESS', ?)",
                new Timestamp(old));
        jdbc.update("INSERT INTO audit_log_extra(event_id, content_json, content_schema_version, created_at) "
                + "VALUES ('old-event', '{}', 1, ?)", new Timestamp(old));

        AuditCleaner cleaner = context.getBean(AuditCleaner.class);
        assertTrue(cleaner.cleanExpired().getDeleted() >= 1);
        assertEquals(0, count());
    }
}
