package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.core.spi.CleanupPolicy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EsAuditCleanerTest {
    private static final long DAY = 86400000L;

    private static final class ScriptedEsAuditClient implements EsAuditClient {
        boolean indexExists = true;
        final Queue<Long> deleteResults = new LinkedList<Long>();
        final List<Integer> maxDocsCalls = new ArrayList<Integer>();
        final List<Long> cutoffs = new ArrayList<Long>();

        @Override
        public void bulkIndex(String index, List<EsAuditDocument> documents) {
        }

        io.github.chad2li.audit.storage.es.EsDeleteResult detailedResult;

        @Override
        public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) {
            cutoffs.add(cutoffEpochMillis);
            maxDocsCalls.add(maxDocs);
            Long next = deleteResults.poll();
            return next == null ? 0L : next;
        }

        @Override
        public io.github.chad2li.audit.storage.es.EsDeleteResult deleteByCreatedAtBeforeDetailed(
                String index, long cutoffEpochMillis, int maxDocs) {
            if (detailedResult != null) {
                cutoffs.add(cutoffEpochMillis);
                maxDocsCalls.add(maxDocs);
                return detailedResult;
            }
            return io.github.chad2li.audit.storage.es.EsDeleteResult.deletedOnly(
                    deleteByCreatedAtBefore(index, cutoffEpochMillis, maxDocs));
        }

        @Override
        public boolean indexExists(String index) {
            return indexExists;
        }

        @Override
        public void createIndex(String index, String createIndexBody) {
        }
    }

    private static EsAuditCleaner cleaner(ScriptedEsAuditClient client, int retentionDays, int cleanupBatchSize) {
        EsAuditProperties properties = new EsAuditProperties();
        properties.setCleanupBatchSize(cleanupBatchSize);
        return new EsAuditCleaner(client, properties, retentionDays);
    }

    @Test
    void cleanExpiredLoopsUntilBelowBatchSize() {
        ScriptedEsAuditClient client = new ScriptedEsAuditClient();
        client.deleteResults.add(2L);
        client.deleteResults.add(2L);
        client.deleteResults.add(1L);
        EsAuditCleaner cleaner = cleaner(client, 180, 2);

        long before = System.currentTimeMillis();
        CleanResult result = cleaner.cleanExpired();
        long after = System.currentTimeMillis();

        assertEquals(5, result.getDeleted());
        assertEquals(3, result.getBatches());
        long expectedCutoff = before - 180 * DAY;
        long cutoff = client.cutoffs.get(0);
        assertTrue(cutoff >= expectedCutoff - 5000 && cutoff <= after - 180 * DAY + 5000,
                "cutoff=" + cutoff + " expected around " + expectedCutoff);
    }

    @Test
    void cleanBeforeRejectsFutureCutoff() {
        EsAuditCleaner cleaner = cleaner(new ScriptedEsAuditClient(), 180, 1000);

        assertThrows(IllegalArgumentException.class,
                () -> cleaner.cleanBefore(System.currentTimeMillis() + 10000, 10));
    }

    @Test
    void missingIndexReturnsZero() {
        ScriptedEsAuditClient client = new ScriptedEsAuditClient();
        client.indexExists = false;
        EsAuditCleaner cleaner = cleaner(client, 180, 2);

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 2);

        assertEquals(0, result.getDeleted());
        assertEquals(0, result.getBatches());
        assertEquals(0, client.maxDocsCalls.size());
    }

    @Test
    void nonPositiveBatchUsesConfiguredDefault() {
        ScriptedEsAuditClient client = new ScriptedEsAuditClient();
        client.deleteResults.add(0L);
        EsAuditCleaner cleaner = cleaner(client, 180, 7);

        cleaner.cleanBefore(System.currentTimeMillis() - DAY, 0);

        assertEquals(1, client.maxDocsCalls.size());
        assertEquals(7, client.maxDocsCalls.get(0).intValue());
    }

    @Test
    void stopsWhenNothingDeleted() {
        ScriptedEsAuditClient client = new ScriptedEsAuditClient();
        client.deleteResults.add(0L);
        EsAuditCleaner cleaner = cleaner(client, 180, 10);

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10);

        assertEquals(0, result.getDeleted());
        assertEquals(0, result.getBatches());
        assertEquals(1, client.maxDocsCalls.size());
    }

    @Test
    void policyMaxBatchesMarksTruncated() {
        ScriptedEsAuditClient client = new ScriptedEsAuditClient();
        client.deleteResults.add(2L);
        client.deleteResults.add(2L);
        client.deleteResults.add(2L);
        EsAuditCleaner cleaner = cleaner(client, 180, 2);

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY,
                new CleanupPolicy(2, 2));

        assertEquals(4, result.getDeleted());
        assertEquals(2, result.getBatches());
        assertTrue(result.isTruncated());
        assertEquals(2, client.maxDocsCalls.size());
    }

    @Test
    void policyStopsWithoutTruncationWhenBatchNotFull() {
        ScriptedEsAuditClient client = new ScriptedEsAuditClient();
        client.deleteResults.add(1L);
        EsAuditCleaner cleaner = cleaner(client, 180, 2);

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY,
                new CleanupPolicy(2, 2));

        assertEquals(1, result.getDeleted());
        assertEquals(1, result.getBatches());
        assertFalse(result.isTruncated());
    }

    @Test
    void detailedResultVersionConflictsMarkTruncated() {
        ScriptedEsAuditClient client = new ScriptedEsAuditClient();
        client.detailedResult = new io.github.chad2li.audit.storage.es.EsDeleteResult(3, 1);
        EsAuditCleaner cleaner = cleaner(client, 180, 10);

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10);

        assertEquals(3, result.getDeleted());
        assertEquals(1, result.getBatches());
        assertTrue(result.isTruncated());
    }

    @Test
    void capsDeletedToInt() {
        ScriptedEsAuditClient client = new ScriptedEsAuditClient();
        client.deleteResults.add((long) Integer.MAX_VALUE + 10L);
        client.deleteResults.add(0L);
        EsAuditCleaner cleaner = cleaner(client, 180, 10);

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10);

        assertEquals(Integer.MAX_VALUE, result.getDeleted());
    }
}
