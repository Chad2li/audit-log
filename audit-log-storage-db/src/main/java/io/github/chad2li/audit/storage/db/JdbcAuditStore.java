package io.github.chad2li.audit.storage.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditStore;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC 审计存储。
 *
 * <p>写入使用独立事务（{@code REQUIRES_NEW}），业务事务回滚不会撤销审计行；
 * 没有事务管理器时退化为自动提交，不依赖 {@code @Transactional} 代理。</p>
 */
public class JdbcAuditStore implements AuditStore {
    private static final String EXTRA_SQL =
            "INSERT INTO audit_log_extra (event_id, content_json, content_schema_version, created_at) " +
                    "VALUES (?, ?, ?, ?)";
    private static final String LOG_SQL =
            "INSERT INTO audit_log (event_id, tenant_id, item_id, rule_id, item_code, rule_code, module, target_type, " +
                    "status, error_type, error_msg, title, content, operator_id, operator_name, trace_id, request_id, " +
                    "ip, target_key_json, cost_ms, rule_revision, item_revision, created_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper mapper = new ObjectMapper();

    public JdbcAuditStore(JdbcTemplate jdbc) {
        this(jdbc, null);
    }

    public JdbcAuditStore(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        if (transactionManager == null) {
            this.transactionTemplate = null;
        } else {
            TransactionTemplate template = new TransactionTemplate(transactionManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.transactionTemplate = template;
        }
    }

    @Override
    public void write(final List<AuditEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        if (transactionTemplate == null) {
            doWrite(events);
            return;
        }
        transactionTemplate.execute(new TransactionCallback<Void>() {
            @Override public Void doInTransaction(org.springframework.transaction.TransactionStatus status) {
                doWrite(events);
                return null;
            }
        });
    }

    private void doWrite(final List<AuditEvent> events) {
        List<AuditEvent> batch = new ArrayList<AuditEvent>(events);
        try {
            insertExtra(batch);
            insertLog(batch);
        } catch (DuplicateKeyException e) {
            for (AuditEvent event : events) {
                List<AuditEvent> single = java.util.Collections.singletonList(event);
                try {
                    insertExtra(single);
                } catch (DuplicateKeyException ignored) {
                    // extra already stored by a previous attempt
                }
                try {
                    insertLog(single);
                } catch (DuplicateKeyException ignored) {
                    // main row already stored by a previous attempt
                }
            }
        }
    }

    private void insertExtra(final List<AuditEvent> events) {
        jdbc.batchUpdate(EXTRA_SQL, new BatchPreparedStatementSetter() {
            @Override public void setValues(PreparedStatement ps, int i) throws SQLException {
                AuditEvent event = events.get(i);
                ps.setString(1, event.getEventId());
                ps.setString(2, json(event));
                ps.setInt(3, event.getContentSchemaVersion());
                ps.setTimestamp(4, new Timestamp(event.getCreatedAt()));
            }
            @Override public int getBatchSize() { return events.size(); }
        });
    }

    private void insertLog(final List<AuditEvent> events) {
        jdbc.batchUpdate(LOG_SQL, new BatchPreparedStatementSetter() {
            @Override public void setValues(PreparedStatement ps, int i) throws SQLException {
                AuditEvent event = events.get(i);
                ps.setString(1, event.getEventId());
                ps.setString(2, event.getTenantId());
                ps.setLong(3, event.getItemId() == null ? 0L : event.getItemId().longValue());
                ps.setLong(4, event.getRuleId() == null ? 0L : event.getRuleId().longValue());
                ps.setString(5, event.getItemCode());
                ps.setString(6, event.getRuleCode());
                ps.setString(7, event.getModule());
                ps.setString(8, event.getTargetType() == null ? AuditEvent.TARGET_TYPE_METHOD : event.getTargetType());
                ps.setString(9, event.getStatus() == null ? AuditEvent.Status.SUCCESS.name() : event.getStatus().name());
                ps.setString(10, event.getErrorType());
                ps.setString(11, event.getErrorMsg());
                ps.setString(12, event.getTitle());
                ps.setString(13, event.getContent());
                ps.setString(14, event.getOperatorId());
                ps.setString(15, event.getOperatorName());
                ps.setString(16, event.getTraceId());
                ps.setString(17, event.getRequestId());
                ps.setString(18, event.getIp());
                ps.setString(19, targetKeyJson(event));
                if (event.getCostMs() == null) { ps.setNull(20, java.sql.Types.INTEGER); } else { ps.setInt(20, event.getCostMs()); }
                if (event.getRuleRevision() == null) { ps.setNull(21, java.sql.Types.BIGINT); } else { ps.setLong(21, event.getRuleRevision()); }
                if (event.getItemRevision() == null) { ps.setNull(22, java.sql.Types.BIGINT); } else { ps.setLong(22, event.getItemRevision()); }
                ps.setTimestamp(23, new Timestamp(event.getCreatedAt()));
            }
            @Override public int getBatchSize() { return events.size(); }
        });
    }

    private String targetKeyJson(AuditEvent event) {
        try {
            return mapper.writeValueAsString(event.getTargetKeyJson() == null
                    ? java.util.Collections.<String, Object>emptyMap() : event.getTargetKeyJson());
        } catch (Exception e) {
            return "{}";
        }
    }

    private String json(AuditEvent event) {
        try {
            return mapper.writeValueAsString(event.getContentJson());
        } catch (Exception e) {
            return "{}";
        }
    }
}
