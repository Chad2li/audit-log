package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DirectAuditDispatcher implements AuditDispatcher {
    private final AuditStore store;
    private final int retainLimit;
    private final List<AuditEvent> events;

    public DirectAuditDispatcher(AuditStore store) {
        this(store, 0);
    }

    /**
     * @param retainLimit 最多在内存中保留的事件数，0 表示不保留（生产路径默认）
     */
    public DirectAuditDispatcher(AuditStore store, int retainLimit) {
        this.store = store;
        this.retainLimit = Math.max(0, retainLimit);
        this.events = this.retainLimit == 0 ? null : new ArrayList<AuditEvent>(this.retainLimit);
    }

    @Override
    public void dispatch(AuditEvent event) {
        synchronized (this) {
            if (events != null && events.size() < retainLimit) {
                events.add(event);
            }
        }
        if (store != null) {
            store.write(Collections.singletonList(event));
        }
    }

    /** 仅用于测试断言；默认构造下为空列表。 */
    public List<AuditEvent> events() {
        synchronized (this) {
            return events == null ? Collections.<AuditEvent>emptyList()
                    : new ArrayList<AuditEvent>(events);
        }
    }
}
