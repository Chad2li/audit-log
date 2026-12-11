package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditStore;

import java.util.List;

/** 把审计事件写入 Elasticsearch。 */
public class EsAuditStore implements AuditStore {
    private final EsAuditClient client;
    private final EsAuditProperties properties;
    private final String index;
    private final String mapping;

    private volatile boolean indexReady;

    public EsAuditStore(EsAuditClient client, EsAuditProperties properties) {
        this.client = client;
        this.properties = properties;
        this.index = properties.requireValidIndex();
        this.mapping = EsAuditMapping.load();
    }

    @Override
    public void write(List<AuditEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        ensureIndex();
        client.bulkIndex(index, EsAuditDocumentMapper.toDocuments(events));
    }

    private void ensureIndex() {
        if (!properties.isAutoCreateIndex() || indexReady) {
            return;
        }
        synchronized (this) {
            if (indexReady) {
                return;
            }
            if (!client.indexExists(index)) {
                client.createIndex(index, mapping);
            }
            indexReady = true;
        }
    }
}
