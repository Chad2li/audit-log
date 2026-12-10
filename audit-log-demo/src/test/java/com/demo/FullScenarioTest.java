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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FullScenarioTest {
    private static ConfigurableApplicationContext context;
    private static UserService userService;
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
        scenarioService = context.getBean(ScenarioService.class);
        jdbc = context.getBean(JdbcTemplate.class);
        snapshots = context.getBean(SnapshotManager.class);
        jdbc.update("INSERT INTO audit_item(id, tenant_id, priority, item_code, module, title_spel, content_spel, "
                + "enabled, revision, deleted) VALUES (100, '', 10, 'scenario.db', 'scenario', '''DB标题''', "
                + "'''DB内容''', 1, 1, 0)");
        jdbc.update("INSERT INTO audit_rule(id, tenant_id, rule_code, item_id, priority, target_type, "
                + "class_pattern, method_pattern, collect_json, enabled, revision, deleted) "
                + "VALUES (200, '', 'db-priority', 100, 10, 'METHOD', 'com.demo.ScenarioService', "
                + "'priorityOnly', '{\"note\":\"''db''\"}', 1, 1, 0)");
        jdbc.update("INSERT INTO audit_item(id, tenant_id, priority, item_code, module, enabled, revision, deleted) "
                + "VALUES (101, 't1', 5, 'scenario.tenant', 'scenario', 1, 2, 0)");
        jdbc.update("INSERT INTO audit_rule(id, tenant_id, rule_code, item_id, priority, target_type, "
                + "class_pattern, method_pattern, collect_json, enabled, revision, deleted) "
                + "VALUES (201, 't1', 'tenant-rule', 101, 5, 'METHOD', 'com.demo.ScenarioService', "
                + "'tenantScoped', '{}', 1, 2, 0)");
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
        jdbc.update("INSERT INTO t_user(id, name, phone) VALUES (1, '张三', '13800138000')");
    }

    private int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
    }

    private Map<String, Object> latest(String itemCode) {
        return jdbc.queryForMap("SELECT l.*, e.title, e.content, e.content_json FROM audit_log l "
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
    void beforeAndAfterConditionsFilterEvents() {
        scenarioService.shape(null);
        sleep();
        assertEquals(0, count());

        scenarioService.shape("ab");
        awaitCount(1);
        assertEquals("scenario.beforeAfter", latest("scenario.beforeAfter").get("item_code"));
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
    }

    @Test
    void dbLogUpdateCapturesOriginalAndChangedColumns() {
        userService.updateName(1L, "李四");

        awaitCount(1);
        Map<String, Object> log = latest("user.update");
        String collect = String.valueOf(log.get("content_json"));
        assertTrue(collect.contains("\"dbLog\""), collect);
        assertTrue(collect.contains("138****8000"), collect);
        assertTrue(collect.contains("\"name\":\"李四\""), collect);
    }

    @Test
    void reencryptingSamePhoneProducesNoDbDiff() {
        String iv = DemoPhoneCodec.newIv();
        jdbc.update("UPDATE t_user SET phone_cipher = ?, phone_iv = ? WHERE id = 1",
                DemoPhoneCodec.encrypt("13800138000", iv), iv);

        userService.reencryptPhone(1L, "13800138000");

        awaitCount(1);
        String json = String.valueOf(latest("user.reencrypt").get("content_json"));
        assertFalse(json.contains("phone_cipher"), json);
        assertFalse(json.contains("\"rows\""), json);
    }

    @Test
    void reencryptingDifferentPhoneRecordsOnlyCipher() {
        String iv = DemoPhoneCodec.newIv();
        jdbc.update("UPDATE t_user SET phone_cipher = ?, phone_iv = ? WHERE id = 1",
                DemoPhoneCodec.encrypt("13800138000", iv), iv);

        userService.reencryptPhone(1L, "13900139000");

        awaitCount(1);
        String json = String.valueOf(latest("user.reencrypt").get("content_json"));
        assertTrue(json.contains("\"phone_cipher\""), json);
        assertFalse(json.contains("\"phone_iv\""), json);
        assertFalse(json.contains("13800138000"), json);
    }

    @Test
    void rollbackRecordsRolledBackStatus() {
        PlatformTransactionManager manager = context.getBean(PlatformTransactionManager.class);
        TransactionTemplate template = new TransactionTemplate(manager);
        template.execute(status -> {
            scenarioService.rollbackUpdate(1L, "王五");
            status.setRollbackOnly();
            return null;
        });

        awaitStatus("ROLLED_BACK");
        Map<String, Object> log = latest("scenario.rollback");
        assertEquals("ROLLED_BACK", log.get("status"));
        assertEquals("张三", userService.find(1L).get("name"));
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
    void cleanerRemovesExpiredRows() {
        long old = System.currentTimeMillis() - 200L * 24 * 3600 * 1000;
        jdbc.update("INSERT INTO audit_log(event_id, tenant_id, item_id, rule_id, item_code, rule_code, module, "
                        + "status, created_at) VALUES ('old-event', '', 1, 1, 'old', 'old', 'demo', 'SUCCESS', ?)",
                new Timestamp(old));
        jdbc.update("INSERT INTO audit_log_extra(event_id, title, content, content_json, created_at) "
                + "VALUES ('old-event', 't', 'c', '{}', ?)", new Timestamp(old));

        AuditCleaner cleaner = context.getBean(AuditCleaner.class);
        assertTrue(cleaner.cleanExpired().getDeleted() >= 1);
        assertEquals(0, count());
    }
}
