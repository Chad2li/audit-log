package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditFailureHandler;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.AuditStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DirectAuditDispatcher implements AuditDispatcher {
    private static final Logger log = LoggerFactory.getLogger(DirectAuditDispatcher.class);

    private final AuditStore store;
    private final AuditFailureHandler failureHandler;
    private final int retainLimit;
    private final List<AuditEvent> events;
    private final AuditMetrics metrics;

    public DirectAuditDispatcher(AuditStore store) {
        this(store, null, 0, null);
    }

    /**
     * @param retainLimit 最多在内存中保留的事件数，0 表示不保留（生产路径默认）
     */
    public DirectAuditDispatcher(AuditStore store, int retainLimit) {
        this(store, null, retainLimit, null);
    }

    public DirectAuditDispatcher(AuditStore store, AuditFailureHandler failureHandler) {
        this(store, failureHandler, 0, null);
    }

    public DirectAuditDispatcher(AuditStore store, AuditFailureHandler failureHandler, int retainLimit) {
        this(store, failureHandler, retainLimit, null);
    }

    public DirectAuditDispatcher(AuditStore store, AuditFailureHandler failureHandler, int retainLimit,
                                 AuditMetrics metrics) {
        this.store = store;
        this.failureHandler = failureHandler;
        this.retainLimit = Math.max(0, retainLimit);
        this.events = this.retainLimit == 0 ? null : new ArrayList<AuditEvent>(this.retainLimit);
        this.metrics = metrics;
    }

    @Override
    public void dispatch(AuditEvent event) {
        synchronized (this) {
            if (events != null && events.size() < retainLimit) {
                events.add(event);
            }
        }
        if (store == null) {
            return;
        }
        long start = System.currentTimeMillis();
        try {
            store.write(Collections.singletonList(event));
            recordWrite(start);
        } catch (RuntimeException e) {
            recordWrite(start);
            routeToFailureHandler(event, e);
        }
    }

    private void recordWrite(long start) {
        if (metrics == null) {
            return;
        }
        try {
            metrics.record("audit.store.write.millis", System.currentTimeMillis() - start,
                    Collections.singletonMap("storage", store.getClass().getSimpleName()));
        } catch (RuntimeException e) {
            log.warn("audit metrics record failed", e);
        }
    }

    private void routeToFailureHandler(AuditEvent event, RuntimeException error) {
        if (failureHandler == null) {
            log.error("audit dispatch failed, event={}", event.getEventId(), error);
            return;
        }
        try {
            failureHandler.handle(event, error);
        } catch (RuntimeException handlerError) {
            log.error("audit failure handler failed, event={}", event.getEventId(), handlerError);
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
