package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.model.AuditEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EsAuditStoreTest {
    private static final class RecordingEsAuditClient implements EsAuditClient {
        boolean indexExistsResult = true;
        int indexExistsCalls;
        int createIndexCalls;
        String createdIndex;
        String createdBody;
        final List<List<EsAuditDocument>> bulkCalls = new ArrayList<List<EsAuditDocument>>();
        boolean throwOnBulk;

        @Override
        public void bulkIndex(String index, List<EsAuditDocument> documents) {
            bulkCalls.add(documents);
            if (throwOnBulk) {
                throw new EsAuditClientException("boom");
            }
        }

        @Override
        public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) {
            return 0;
        }

        @Override
        public boolean indexExists(String index) {
            indexExistsCalls++;
            return indexExistsResult;
        }

        @Override
        public void createIndex(String index, String createIndexBody) {
            createIndexCalls++;
            createdIndex = index;
            createdBody = createIndexBody;
        }
    }

    private static EsAuditStore store(RecordingEsAuditClient client, boolean autoCreate) {
        EsAuditProperties properties = new EsAuditProperties();
        properties.setAutoCreateIndex(autoCreate);
        return new EsAuditStore(client, properties);
    }

    private static AuditEvent event(String id) {
        AuditEvent e = new AuditEvent();
        e.setEventId(id);
        return e;
    }

    @Test
    void writeCreatesIndexOnce() {
        RecordingEsAuditClient client = new RecordingEsAuditClient();
        client.indexExistsResult = false;
        EsAuditStore store = store(client, true);

        store.write(Collections.singletonList(event("e1")));
        store.write(Collections.singletonList(event("e2")));

        assertEquals(1, client.indexExistsCalls);
        assertEquals(1, client.createIndexCalls);
        assertEquals("audit_log", client.createdIndex);
        assertEquals(EsAuditMapping.load(), client.createdBody);
        assertEquals(2, client.bulkCalls.size());
    }

    @Test
    void skipsCreateWhenIndexExists() {
        RecordingEsAuditClient client = new RecordingEsAuditClient();
        client.indexExistsResult = true;
        EsAuditStore store = store(client, true);

        store.write(Collections.singletonList(event("e1")));

        assertEquals(1, client.indexExistsCalls);
        assertEquals(0, client.createIndexCalls);
        assertEquals(1, client.bulkCalls.size());
    }

    @Test
    void skipsCreateWhenAutoCreateDisabled() {
        RecordingEsAuditClient client = new RecordingEsAuditClient();
        client.indexExistsResult = false;
        EsAuditStore store = store(client, false);

        store.write(Collections.singletonList(event("e1")));

        assertEquals(0, client.indexExistsCalls);
        assertEquals(0, client.createIndexCalls);
        assertEquals(1, client.bulkCalls.size());
    }

    @Test
    void emptyOrNullListDoesNothing() {
        RecordingEsAuditClient client = new RecordingEsAuditClient();
        EsAuditStore store = store(client, true);

        store.write(null);
        store.write(Collections.<AuditEvent>emptyList());

        assertEquals(0, client.indexExistsCalls);
        assertEquals(0, client.createIndexCalls);
        assertEquals(0, client.bulkCalls.size());
    }

    @Test
    void bulkFailurePropagates() {
        RecordingEsAuditClient client = new RecordingEsAuditClient();
        client.throwOnBulk = true;
        EsAuditStore store = store(client, true);

        assertThrows(EsAuditClientException.class, () -> store.write(Collections.singletonList(event("e1"))));
    }

    @Test
    void documentsUseEventId() {
        RecordingEsAuditClient client = new RecordingEsAuditClient();
        EsAuditStore store = store(client, true);

        store.write(Collections.singletonList(event("e1")));

        assertEquals(1, client.bulkCalls.size());
        assertEquals("e1", client.bulkCalls.get(0).get(0).getId());
    }

    @Test
    void rejectsInvalidIndex() {
        EsAuditProperties properties = new EsAuditProperties();
        properties.setIndex("Audit_Log");

        assertThrows(IllegalArgumentException.class,
                () -> new EsAuditStore(new RecordingEsAuditClient(), properties));
    }
}
