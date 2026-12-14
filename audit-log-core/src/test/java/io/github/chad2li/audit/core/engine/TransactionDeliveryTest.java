package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditInvocation;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TransactionDeliveryTest {
    @AfterEach
    void cleanup() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private AuditEngine engine(DeliveryPolicy policy, final List<AuditEvent> events) {
        AuditItem item = new AuditItem();
        item.setId(1L); item.setItemCode("LOGIN"); item.setModule("用户"); item.setPriority(1);
        AuditRule rule = new AuditRule();
        rule.setId(1L); rule.setRuleCode("R1"); rule.setItemId(1L); rule.setPriority(1);
        rule.setTargetType(AuditRule.TargetType.METHOD);
        rule.setConditionJson("{\"classPattern\":\"com.demo.UserService\",\"methodPattern\":\"update*\"}");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        final AuditSnapshot snapshot = new DefaultAuditSnapshot(1, Collections.singletonList(rule),
                Collections.<String, List<AuditRule>>emptyMap(), items);
        SnapshotManager manager = new SnapshotManager(Collections.<AuditConfigSource>singletonList(new AuditConfigSource() {
            @Override public String name() { return "test"; }
            @Override public AuditSnapshot load() { return snapshot; }
        }));
        SpelSandbox sandbox = new SpelSandbox();
        AuditContextProvider provider = new AuditContextProvider() {
            @Override public AuditSubject current() { return new AuditSubject(); }
        };
        AuditDispatcher dispatcher = new AuditDispatcher() {
            @Override public void dispatch(AuditEvent event) { events.add(event); }
        };
        AuditEventPublisher publisher = new AuditEventPublisher(dispatcher, policy);
        return new AuditEngine(manager, new RuleMatcher(), sandbox,
                new CollectEngine(sandbox, Collections.emptyList()), new RenderEngine(sandbox),
                provider, publisher, null);
    }

    private AuditInvocation invocation() {
        MethodInfo method = new MethodInfo();
        method.setClassName("com.demo.UserService");
        method.setMethodName("updateName");
        method.setReturnTypeName("void");
        return new AuditInvocation() {
            @Override public MethodInfo method() { return method; }
            @Override public Object[] args() { return new Object[0]; }
            @Override public Object proceed() { return "ok"; }
        };
    }

    private void completeRollback() {
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        for (TransactionSynchronization sync : syncs) {
            sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        }
    }

    private void completeCommit() {
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        for (TransactionSynchronization sync : syncs) {
            sync.afterCommit();
            sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
        }
    }

    @Test
    void alwaysDeliversRolledBackEvent() throws Throwable {
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(DeliveryPolicy.ALWAYS, events);
        TransactionSynchronizationManager.initSynchronization();
        engine.intercept(invocation());
        completeRollback();
        assertEquals(1, events.size());
        assertEquals(AuditEvent.Status.ROLLED_BACK, events.get(0).getStatus());
    }

    @Test
    void onCommitDropsRolledBackEvent() throws Throwable {
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(DeliveryPolicy.ON_COMMIT, events);
        TransactionSynchronizationManager.initSynchronization();
        engine.intercept(invocation());
        completeRollback();
        assertEquals(0, events.size());
    }

    @Test
    void noTransactionDeliversImmediately() throws Throwable {
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        engine(DeliveryPolicy.ALWAYS, events).intercept(invocation());
        assertEquals(1, events.size());
        assertEquals(AuditEvent.Status.SUCCESS, events.get(0).getStatus());
    }

    @Test
    void publishAllRegistersSingleSynchronizationAndDeliversBatch() {
        final List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEventPublisher publisher = new AuditEventPublisher(new AuditDispatcher() {
            @Override public void dispatch(AuditEvent event) { events.add(event); }
            @Override public void dispatchAll(List<AuditEvent> batch) { events.addAll(batch); }
        }, DeliveryPolicy.ALWAYS);
        TransactionSynchronizationManager.initSynchronization();
        AuditEvent first = new AuditEvent();
        first.setEventId("e1");
        AuditEvent second = new AuditEvent();
        second.setEventId("e2");
        publisher.publishAll(Arrays.asList(first, second));
        assertEquals(1, TransactionSynchronizationManager.getSynchronizations().size());
        completeCommit();
        assertEquals(2, events.size());
    }
}
