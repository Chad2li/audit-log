package io.github.chad2li.audit.storage.db;

import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.core.spi.CleanupPolicy;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.util.List;

public class JdbcAuditCleaner implements AuditCleaner {
    private static final long DAY_MILLIS = 24L * 60L * 60L * 1000L;

    private final JdbcTemplate jdbc;
    private final int retentionDays;
    private final int defaultBatchSize;

    public JdbcAuditCleaner(JdbcTemplate jdbc, int retentionDays) {
        this(jdbc, retentionDays, 1000);
    }

    public JdbcAuditCleaner(JdbcTemplate jdbc, int retentionDays, int defaultBatchSize) {
        this.jdbc = jdbc;
        this.retentionDays = retentionDays;
        this.defaultBatchSize = defaultBatchSize;
    }

    @Override
    public CleanResult cleanExpired() {
        long cutoff = System.currentTimeMillis() - retentionDays * DAY_MILLIS;
        return cleanBefore(cutoff, CleanupPolicy.ofBatchSize(defaultBatchSize));
    }

    @Override
    public CleanResult cleanBefore(long epochMillis, int batchSize) {
        return cleanBefore(epochMillis, CleanupPolicy.ofBatchSize(batchSize));
    }

    @Override
    public CleanResult cleanBefore(long epochMillis, CleanupPolicy policy) {
        if (epochMillis > System.currentTimeMillis()) {
            throw new IllegalArgumentException("cutoff must not be in the future");
        }
        CleanupPolicy effective = policy == null ? CleanupPolicy.ofBatchSize(defaultBatchSize) : policy;
        int size = effective.batchSize();
        Timestamp cutoff = new Timestamp(epochMillis);
        int deleted = 0;
        int batches = 0;
        boolean truncated = false;
        while (true) {
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM audit_log WHERE created_at < ? ORDER BY id LIMIT ?",
                    Long.class, cutoff, Integer.valueOf(size));
            if (ids.isEmpty()) {
                break;
            }
            deleted += deleteByIds("audit_log", "id", ids);
            batches++;
            if (ids.size() < size) {
                break;
            }
            if (effective.hasBatchLimit() && batches >= effective.maxBatches()) {
                truncated = true;
                break;
            }
        }
        if (!truncated) {
            while (true) {
                List<String> eventIds = jdbc.queryForList(
                        "SELECT event_id FROM audit_log_extra WHERE created_at < ? ORDER BY created_at LIMIT ?",
                        String.class, cutoff, Integer.valueOf(size));
                if (eventIds.isEmpty()) {
                    break;
                }
                deleteStrings("audit_log_extra", "event_id", eventIds);
                batches++;
                if (eventIds.size() < size) {
                    break;
                }
                if (effective.hasBatchLimit() && batches >= effective.maxBatches()) {
                    truncated = true;
                    break;
                }
            }
        }
        return new CleanResult(deleted, batches, truncated);
    }

    private int deleteByIds(String table, String column, List<Long> ids) {
        StringBuilder sql = new StringBuilder("DELETE FROM ").append(table).append(" WHERE ").append(column).append(" IN (");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) { sql.append(','); }
            sql.append('?');
        }
        sql.append(')');
        return jdbc.update(sql.toString(), ids.toArray());
    }

    private int deleteStrings(String table, String column, List<String> values) {
        StringBuilder sql = new StringBuilder("DELETE FROM ").append(table).append(" WHERE ").append(column).append(" IN (");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) { sql.append(','); }
            sql.append('?');
        }
        sql.append(')');
        return jdbc.update(sql.toString(), values.toArray());
    }
}
