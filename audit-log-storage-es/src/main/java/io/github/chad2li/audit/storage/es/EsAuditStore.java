package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditStore;

import java.util.List;

/** 把审计事件写入 Elasticsearch。 */
public class EsAuditStore implements AuditStore {
    private final EsAuditClient client;
    private final String index;
    private final EsIndexLifecycle indexLifecycle;

    public EsAuditStore(EsAuditClient client, EsAuditProperties properties) {
        this.client = client;
        this.index = properties.requireValidIndex();
        this.indexLifecycle = new EsIndexLifecycle(client, index, EsAuditMapping.load(),
                properties.isAutoCreateIndex());
    }

    @Override
    public void write(List<AuditEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        indexLifecycle.ensureIndex();
        client.bulkIndex(index, EsAuditDocumentMapper.toDocuments(events));
    }
}
