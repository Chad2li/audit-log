package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditSnapshot;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** METHOD/DB 引擎测试共用的快照、上下文与投递夹具。 */
final class EngineTestSupport {
    private EngineTestSupport() {
    }

    static AuditSnapshot snapshot(long revision, List<AuditRule> rules, Map<Long, AuditItem> items) {
        return new DefaultAuditSnapshot(revision, rules,
                Collections.<String, List<AuditRule>>emptyMap(), items);
    }

    static SnapshotManager manager(final AuditSnapshot snapshot) {
        return new SnapshotManager(Collections.<AuditConfigSource>singletonList(
                new AuditConfigSource() {
                    @Override public String name() { return "test"; }
                    @Override public AuditSnapshot load() { return snapshot; }
                }));
    }

    static AuditSubject subject(String tenantId, String operatorName) {
        AuditSubject subject = new AuditSubject();
        subject.setTenantId(tenantId);
        subject.setOperatorName(operatorName);
        return subject;
    }

    static AuditContextProvider contextProvider(final AuditSubject subject) {
        return new AuditContextProvider() {
            @Override public AuditSubject current() { return subject; }
        };
    }

    static AuditEventPublisher publisher(final List<AuditEvent> events) {
        return new AuditEventPublisher(new AuditDispatcher() {
            @Override public void dispatch(AuditEvent event) { events.add(event); }
        }, DeliveryPolicy.ALWAYS);
    }
}
