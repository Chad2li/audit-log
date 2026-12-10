package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditFailureHandler;
import io.github.chad2li.audit.core.spi.AuditStore;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AsyncAuditDispatcherTest {
    @Test
    void shutdownDrainsAllEvents() {
        final List<AuditEvent> stored = Collections.synchronizedList(new ArrayList<AuditEvent>());
        AuditStore store = new AuditStore() {
            @Override public void write(List<AuditEvent> events) { stored.addAll(events); }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(100, 10, store, null, OverflowPolicy.BLOCK);
        for (int i = 0; i < 25; i++) {
            dispatcher.dispatch(new AuditEvent());
        }
        dispatcher.shutdown(3000);
        assertEquals(25, stored.size());
    }

    @Test
    void storeFailureGoesToFailureHandler() {
        final AtomicInteger failed = new AtomicInteger();
        AuditStore store = new AuditStore() {
            @Override public void write(List<AuditEvent> events) { throw new IllegalStateException("db down"); }
        };
        AuditFailureHandler handler = new AuditFailureHandler() {
            @Override public void handle(AuditEvent event, Throwable error) { failed.incrementAndGet(); }
        };
        AsyncAuditDispatcher dispatcher = new AsyncAuditDispatcher(10, 1, store, handler, OverflowPolicy.BLOCK);
        dispatcher.dispatch(new AuditEvent());
        dispatcher.shutdown(3000);
        assertEquals(1, failed.get());
    }
}
