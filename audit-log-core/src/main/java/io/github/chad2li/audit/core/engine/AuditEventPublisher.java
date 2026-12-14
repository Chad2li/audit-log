package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.model.AuditEvent;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * METHOD 与 DB 事件共用的投递策略：ALWAYS/ON_COMMIT/IMMEDIATE 与事务同步。
 * 同一语句产出的多条事件只注册一个事务同步，提交/回滚时批量投递。
 */
public class AuditEventPublisher {
    private final AuditDispatcher dispatcher;
    private final DeliveryPolicy deliveryPolicy;

    public AuditEventPublisher(AuditDispatcher dispatcher, DeliveryPolicy deliveryPolicy) {
        this.dispatcher = dispatcher;
        this.deliveryPolicy = deliveryPolicy == null ? DeliveryPolicy.ALWAYS : deliveryPolicy;
    }

    public void publish(AuditEvent event) {
        if (event == null) {
            return;
        }
        publishAll(Collections.singletonList(event));
    }

    public void publishAll(final List<AuditEvent> events) {
        if (dispatcher == null || events == null || events.isEmpty()) {
            return;
        }
        final List<AuditEvent> batch = Collections.unmodifiableList(new ArrayList<AuditEvent>(events));
        if (deliveryPolicy == DeliveryPolicy.IMMEDIATE
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            dispatcher.dispatchAll(batch);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                if (deliveryPolicy == DeliveryPolicy.ON_COMMIT) {
                    dispatcher.dispatchAll(batch);
                }
            }

            @Override
            public void afterCompletion(int status) {
                if (deliveryPolicy == DeliveryPolicy.ALWAYS) {
                    if (status == TransactionSynchronization.STATUS_ROLLED_BACK) {
                        for (AuditEvent event : batch) {
                            event.setStatus(AuditEvent.Status.ROLLED_BACK);
                        }
                    }
                    dispatcher.dispatchAll(batch);
                }
            }
        });
    }
}
