package io.github.chad2li.audit.storage.es;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EsIndexLifecycleTest {
    private static final class StubClient implements EsAuditClient {
        boolean exists;
        int existsCalls;
        int createCalls;
        RuntimeException createFailure;

        @Override public void bulkIndex(String index, List<EsAuditDocument> documents) { }
        @Override public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) { return 0; }
        @Override public boolean indexExists(String index) {
            existsCalls++;
            return exists;
        }
        @Override public void createIndex(String index, String createIndexBody) {
            createCalls++;
            if (createFailure != null) {
                throw createFailure;
            }
            exists = true;
        }
    }

    @Test
    void createsOnlyOnceWhenMissing() {
        StubClient client = new StubClient();
        EsIndexLifecycle lifecycle = new EsIndexLifecycle(client, "audit_log", "{}", true);

        lifecycle.ensureIndex();
        lifecycle.ensureIndex();

        assertEquals(1, client.createCalls);
        assertEquals(1, client.existsCalls);
        assertTrue(lifecycle.isReady());
    }

    @Test
    void failureDoesNotMarkReadyAndRetries() {
        StubClient client = new StubClient();
        client.createFailure = new EsAuditClientException("create failed");
        EsIndexLifecycle lifecycle = new EsIndexLifecycle(client, "audit_log", "{}", true);

        assertThrows(EsAuditClientException.class, lifecycle::ensureIndex);
        assertFalse(lifecycle.isReady());

        client.createFailure = null;
        lifecycle.ensureIndex();
        assertTrue(lifecycle.isReady());
        assertEquals(2, client.createCalls);
    }

    @Test
    void autoCreateDisabledSkipsClient() {
        StubClient client = new StubClient();
        EsIndexLifecycle lifecycle = new EsIndexLifecycle(client, "audit_log", "{}", false);

        lifecycle.ensureIndex();

        assertEquals(0, client.existsCalls);
        assertEquals(0, client.createCalls);
    }

    @Test
    void invalidateForcesRecheck() {
        StubClient client = new StubClient();
        EsIndexLifecycle lifecycle = new EsIndexLifecycle(client, "audit_log", "{}", true);
        lifecycle.ensureIndex();
        lifecycle.invalidate();
        client.exists = false;

        lifecycle.ensureIndex();

        assertEquals(2, client.createCalls);
    }
}
