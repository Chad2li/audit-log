package io.github.chad2li.audit.storage.db;

import io.github.chad2li.audit.core.model.AuditEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcAuditStoreTest {
    private JdbcTemplate jdbc;
    private DriverManagerDataSource dataSource;

    @BeforeEach
    void setUp() {
        dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:store_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("audit-log-storage-mysql.sql")).execute(dataSource);
        jdbc = new JdbcTemplate(dataSource);
    }

    private AuditEvent event(String id) {
        AuditEvent event = new AuditEvent();
        event.setEventId(id);
        event.setItemId(1L);
        event.setRuleId(2L);
        event.setItemCode("LOGIN");
        event.setRuleCode("R1");
        event.setModule("用户中心");
        event.setTitle("登录");
        event.setContent("张三登录");
        event.getContentJson().put("name", "张三");
        return event;
    }

    @Test
    void writesMainAndExtraTables() {
        JdbcAuditStore store = new JdbcAuditStore(jdbc);
        store.write(Arrays.asList(event("e1"), event("e2")));

        assertEquals(Integer.valueOf(2), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class));
        assertEquals(Integer.valueOf(2), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log_extra", Integer.class));
        String json = jdbc.queryForObject("SELECT content_json FROM audit_log_extra WHERE event_id = 'e1'", String.class);
        assertTrue(json.contains("张三"));
        java.util.Map<String, Object> row = jdbc.queryForMap(
                "SELECT * FROM audit_log WHERE event_id = 'e1'");
        assertEquals("METHOD", row.get("target_type"));
        assertEquals("登录", row.get("title"));
        assertEquals("张三登录", row.get("content"));
        assertEquals("{}", row.get("target_key_json"));
        java.util.Map<String, Object> extra = jdbc.queryForMap(
                "SELECT * FROM audit_log_extra WHERE event_id = 'e1'");
        assertEquals(Integer.valueOf(1), extra.get("content_schema_version"));
        assertTrue(!extra.containsKey("title"));
        assertTrue(!extra.containsKey("content"));
    }

    @Test
    void storesContentJsonLargerThanTextColumnLimit() {
        AuditEvent event = event("e1");
        StringBuilder big = new StringBuilder(100000);
        for (int i = 0; i < 100000; i++) {
            big.append('x');
        }
        event.getContentJson().put("big", big.toString());

        new JdbcAuditStore(jdbc).write(Collections.singletonList(event));

        String json = jdbc.queryForObject(
                "SELECT content_json FROM audit_log_extra WHERE event_id = 'e1'", String.class);
        assertTrue(json.length() > 65535);
    }

    @Test
    void storesDbEventTargetTypeSchemaVersionAndTargetKeyJson() {
        AuditEvent event = event("db1");
        event.setTargetType(AuditEvent.TARGET_TYPE_DB);
        event.setContentSchemaVersion(2);
        event.getTargetKeyJson().put("id", 42L);
        event.getTargetKeyJson().put("user_code", "U001");
        event.setTargetType(AuditEvent.TARGET_TYPE_DB);

        new JdbcAuditStore(jdbc).write(Collections.singletonList(event));

        java.util.Map<String, Object> row = jdbc.queryForMap(
                "SELECT * FROM audit_log WHERE event_id = 'db1'");
        assertEquals("DB", row.get("target_type"));
        assertTrue(String.valueOf(row.get("target_key_json")).contains("\"id\":42"));
        assertTrue(String.valueOf(row.get("target_key_json")).contains("\"user_code\":\"U001\""));
        assertEquals(Integer.valueOf(2), jdbc.queryForObject(
                "SELECT content_schema_version FROM audit_log_extra WHERE event_id = 'db1'", Integer.class));
    }

    @Test
    void duplicateEventIsIdempotent() {
        JdbcAuditStore store = new JdbcAuditStore(jdbc);
        store.write(Collections.singletonList(event("e1")));
        store.write(Collections.singletonList(event("e1")));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class));
    }

    @Test
    void duplicateEventIsIdempotentWithRequiresNew() {
        JdbcAuditStore store = new JdbcAuditStore(jdbc,
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource));
        store.write(Collections.singletonList(event("e1")));
        store.write(Collections.singletonList(event("e1")));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log_extra", Integer.class));
    }

    @Test
    void retryStillWritesMainRowWhenExtraAlreadyExists() {
        AuditEvent event = event("e1");
        jdbc.update("INSERT INTO audit_log_extra(event_id, content_json, content_schema_version, created_at) "
                + "VALUES (?, ?, ?, ?)", event.getEventId(), "{}", 1,
                new java.sql.Timestamp(event.getCreatedAt()));

        new JdbcAuditStore(jdbc).write(Collections.singletonList(event));

        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log_extra", Integer.class));
    }

    @Test
    void auditRowsSurviveBusinessRollbackWithRequiresNew() {
        final org.springframework.transaction.support.TransactionTemplate outer =
                new org.springframework.transaction.support.TransactionTemplate(
                        new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource));
        final JdbcAuditStore store = new JdbcAuditStore(jdbc,
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource));

        try {
            outer.execute(new org.springframework.transaction.support.TransactionCallback<Void>() {
                @Override public Void doInTransaction(org.springframework.transaction.TransactionStatus status) {
                    jdbc.update("INSERT INTO audit_log_extra(event_id, content_json, created_at) "
                            + "VALUES ('business', '{}', CURRENT_TIMESTAMP)");
                    store.write(Collections.singletonList(event("e1")));
                    throw new IllegalStateException("business failure");
                }
            });
        } catch (IllegalStateException expected) {
            // 业务事务回滚
        }

        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE event_id = 'e1'", Integer.class));
        assertEquals(Integer.valueOf(0), jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_log_extra WHERE event_id = 'business'", Integer.class));
    }

    @Test
    void writeWithoutTransactionManagerUsesAutocommit() {
        new JdbcAuditStore(jdbc).write(Collections.singletonList(event("e1")));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE event_id = 'e1'", Integer.class));
    }
}
