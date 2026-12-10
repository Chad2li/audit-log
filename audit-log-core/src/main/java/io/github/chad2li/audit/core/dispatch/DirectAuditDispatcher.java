package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DirectAuditDispatcher implements AuditDispatcher {
    private final AuditStore store;
    private final List<AuditEvent> events = Collections.synchronizedList(new ArrayList<AuditEvent>());

    public DirectAuditDispatcher(AuditStore store) {
        this.store = store;
    }

    @Override
    public void dispatch(AuditEvent event) {
        events.add(event);
        if (store != null) {
            store.write(Collections.singletonList(event));
        }
    }

    public List<AuditEvent> events() {
        return events;
    }
}
