package io.github.chad2li.audit.storage.db;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.core.spi.CleanupPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcAuditCleanerTest {
    private static final long DAY = 24L * 60L * 60L * 1000L;
    private JdbcTemplate jdbc;
    private JdbcAuditStore store;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:clean_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("audit-log-storage-mysql.sql")).execute(ds);
        jdbc = new JdbcTemplate(ds);
        store = new JdbcAuditStore(jdbc);
    }

    private AuditEvent old(String id) {
        AuditEvent event = new AuditEvent();
        event.setEventId(id);
        event.setItemId(1L); event.setRuleId(1L);
        event.setItemCode("A"); event.setRuleCode("R"); event.setModule("M");
        event.setCreatedAt(System.currentTimeMillis() - 200L * DAY);
        return event;
    }

    @Test
    void deletesExpiredRowsFromBothTables() {
        store.write(java.util.Collections.singletonList(old("old1")));
        AuditEvent fresh = old("new1");
        fresh.setCreatedAt(System.currentTimeMillis());
        store.write(java.util.Collections.singletonList(fresh));

        JdbcAuditCleaner cleaner = new JdbcAuditCleaner(jdbc, 180, 1);
        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - 180L * DAY, 1);

        assertEquals(1, result.getDeleted());
        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class));
        assertEquals(Integer.valueOf(1), jdbc.queryForObject("SELECT COUNT(*) FROM audit_log_extra", Integer.class));
        assertEquals(0, cleaner.cleanBefore(System.currentTimeMillis() - 180L * DAY, 1).getDeleted());
    }

    @Test
    void rejectsFutureCutoff() {
        assertThrows(IllegalArgumentException.class,
                () -> new JdbcAuditCleaner(jdbc, 180).cleanBefore(System.currentTimeMillis() + 10000L, 10));
    }
    @Test
    void policyMaxBatchesStopsAndMarksTruncated() {
        java.util.List<AuditEvent> events = new java.util.ArrayList<AuditEvent>();
        for (int i = 0; i < 5; i++) {
            events.add(old("bulk" + i));
        }
        store.write(events);
        JdbcAuditCleaner cleaner = new JdbcAuditCleaner(jdbc, 180, 2);

        CleanResult first = cleaner.cleanBefore(System.currentTimeMillis() - 180L * DAY,
                new CleanupPolicy(2, 2));

        assertEquals(4, first.getDeleted());
        assertEquals(2, first.getBatches());
        assertTrue(first.isTruncated());
        assertEquals(Integer.valueOf(1),
                jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class));

        CleanResult rest = cleaner.cleanBefore(System.currentTimeMillis() - 180L * DAY,
                new CleanupPolicy(2, 10));
        assertEquals(1, rest.getDeleted());
        org.junit.jupiter.api.Assertions.assertFalse(rest.isTruncated());
        assertEquals(Integer.valueOf(0),
                jdbc.queryForObject("SELECT COUNT(*) FROM audit_log_extra", Integer.class));
    }

}
