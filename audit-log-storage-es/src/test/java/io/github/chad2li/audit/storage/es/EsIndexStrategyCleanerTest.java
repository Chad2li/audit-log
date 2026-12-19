package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.spi.CleanResult;
import io.github.chad2li.audit.core.spi.CleanupPolicy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EsIndexStrategyCleanerTest {
    private static final long DAY = 86400000L;

    private static final class MultiIndexClient implements EsAuditClient {
        final List<String> listedPatterns = new ArrayList<String>();
        final Map<String, List<Long>> deleteScript = new LinkedHashMap<String, List<Long>>();
        final List<String> deleteIndices = new ArrayList<String>();
        boolean rejectWildcard;
        boolean listFailure;

        @Override public void bulkIndex(String index, List<EsAuditDocument> documents) { }

        @Override
        public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) {
            return deleteByCreatedAtBeforeDetailed(index, cutoffEpochMillis, maxDocs).getDeleted();
        }

        @Override
        public EsDeleteResult deleteByCreatedAtBeforeDetailed(String index, long cutoffEpochMillis, int maxDocs) {
            deleteIndices.add(index);
            List<Long> script = deleteScript.get(index);
            if (script == null || script.isEmpty()) {
                return new EsDeleteResult(0, 0);
            }
            long value = script.remove(0);
            if (value < 0) {
                return new EsDeleteResult(-value, 1);
            }
            return new EsDeleteResult(value, 0);
        }

        @Override public boolean indexExists(String index) { return true; }
        @Override public void createIndex(String index, String createIndexBody) { }

        @Override
        public List<String> listIndices(String pattern) {
            listedPatterns.add(pattern);
            if (listFailure) {
                throw new EsAuditClientException("list boom");
            }
            if (pattern.contains("*") && rejectWildcard) {
                throw new UnsupportedOperationException("wildcard unsupported");
            }
            if ("audit_log".equals(pattern)) {
                return Collections.singletonList("audit_log");
            }
            if ("audit_log-*".equals(pattern)) {
                return Arrays.asList("audit_log-20261218", "audit_log-t1-20261218", "audit_log-20261218");
            }
            if ("abc-*".equals(pattern)) {
                return Arrays.asList("abc-20261218", "abc-t1-20261218");
            }
            return Collections.emptyList();
        }
    }

    private static EsAuditProperties props(String index, boolean autoCreate) {
        EsAuditProperties p = new EsAuditProperties();
        p.setIndex(index);
        p.setAutoCreateIndex(autoCreate);
        p.setCleanupBatchSize(10);
        return p;
    }

    @Test
    void ilmManagedCleanerDoesNothing() {
        MultiIndexClient client = new MultiIndexClient();
        EsAuditProperties p = props("abc-{yyyyMMdd}", true);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180, new TemplateEsIndexNameStrategy(p));

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10);

        assertEquals(0, result.getDeleted());
        assertEquals(0, result.getBatches());
        assertFalse(result.isTruncated());
        assertTrue(client.listedPatterns.isEmpty());
        assertTrue(client.deleteIndices.isEmpty());
    }

    @Test
    void dynamicAutoFalseCleansAllMatchingIndices() {
        MultiIndexClient client = new MultiIndexClient();
        client.deleteScript.put("abc-20261218", new ArrayList<Long>(Arrays.asList(2L, 1L)));
        client.deleteScript.put("abc-t1-20261218", new ArrayList<Long>(Arrays.asList(2L, 0L)));
        EsAuditProperties p = props("abc-{yyyyMMdd}", false);
        p.setCleanupBatchSize(2);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180, new TemplateEsIndexNameStrategy(p));

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 2);

        assertEquals(Collections.singletonList("abc-*"), client.listedPatterns);
        assertEquals(5, result.getDeleted());
        assertEquals(3, result.getBatches());
        assertFalse(result.isTruncated());
        assertEquals(Arrays.asList("abc-20261218", "abc-20261218", "abc-t1-20261218", "abc-t1-20261218"),
                client.deleteIndices);
    }

    @Test
    void dynamicAutoTrueWithIlmDisabledStillCleans() {
        MultiIndexClient client = new MultiIndexClient();
        client.deleteScript.put("abc-20261218", new ArrayList<Long>(Collections.singletonList(1L)));
        EsAuditProperties p = props("abc-{yyyyMMdd}", true);
        p.getIlm().setEnabled(false);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180, new TemplateEsIndexNameStrategy(p));

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10);

        assertEquals(1, result.getDeleted());
        assertEquals(Collections.singletonList("abc-*"), client.listedPatterns);
    }

    @Test
    void dynamicCleanerPropagatesListFailureAndUnsupportedWildcard() {
        MultiIndexClient client = new MultiIndexClient();
        client.listFailure = true;
        EsAuditProperties p = props("abc-{yyyyMMdd}", false);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180, new TemplateEsIndexNameStrategy(p));
        assertThrows(EsAuditClientException.class,
                () -> cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10));

        MultiIndexClient oldClient = new MultiIndexClient();
        oldClient.rejectWildcard = true;
        EsAuditCleaner oldCleaner = new EsAuditCleaner(oldClient, p, 180, new TemplateEsIndexNameStrategy(p));
        assertThrows(UnsupportedOperationException.class,
                () -> oldCleaner.cleanBefore(System.currentTimeMillis() - DAY, 10));
    }

    @Test
    void staticCleanerCoversExactAndTenantWildcard() {
        MultiIndexClient client = new MultiIndexClient();
        client.deleteScript.put("audit_log", new ArrayList<Long>(Collections.singletonList(1L)));
        client.deleteScript.put("audit_log-t1-20261218", new ArrayList<Long>(Collections.singletonList(1L)));
        EsAuditProperties p = props("audit_log", false);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180);

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10);

        assertEquals(Arrays.asList("audit_log", "audit_log-*"), client.listedPatterns);
        assertEquals(2, result.getDeleted());
        assertEquals(Arrays.asList("audit_log", "audit_log-20261218", "audit_log-t1-20261218"),
                client.deleteIndices);
    }

    @Test
    void staticCleanerToleratesWildcardUnsupportedForLegacyClient() {
        MultiIndexClient client = new MultiIndexClient();
        client.rejectWildcard = true;
        client.deleteScript.put("audit_log", new ArrayList<Long>(Collections.singletonList(1L)));
        EsAuditProperties p = props("audit_log", false);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180);

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10);

        assertEquals(1, result.getDeleted());
        assertEquals(Collections.singletonList("audit_log"), client.deleteIndices);
    }

    @Test
    void batchLimitAcrossIndicesMarksTruncatedAndStops() {
        MultiIndexClient client = new MultiIndexClient();
        client.deleteScript.put("abc-20261218", new ArrayList<Long>(Arrays.asList(2L, 2L, 2L)));
        client.deleteScript.put("abc-t1-20261218", new ArrayList<Long>(Arrays.asList(2L, 2L)));
        EsAuditProperties p = props("abc-{yyyyMMdd}", false);
        p.setCleanupBatchSize(2);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180, new TemplateEsIndexNameStrategy(p));

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, new CleanupPolicy(2, 2));

        assertEquals(4, result.getDeleted());
        assertEquals(2, result.getBatches());
        assertTrue(result.isTruncated());
        assertEquals(Arrays.asList("abc-20261218", "abc-20261218"), client.deleteIndices);
    }

    @Test
    void versionConflictMarksTruncatedAndStopsAllIndices() {
        MultiIndexClient client = new MultiIndexClient();
        client.deleteScript.put("abc-20261218", new ArrayList<Long>(Collections.singletonList(-3L)));
        client.deleteScript.put("abc-t1-20261218", new ArrayList<Long>(Collections.singletonList(1L)));
        EsAuditProperties p = props("abc-{yyyyMMdd}", false);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180, new TemplateEsIndexNameStrategy(p));

        CleanResult result = cleaner.cleanBefore(System.currentTimeMillis() - DAY, 10);

        assertEquals(3, result.getDeleted());
        assertEquals(1, result.getBatches());
        assertTrue(result.isTruncated());
        assertEquals(Collections.singletonList("abc-20261218"), client.deleteIndices);
    }

    @Test
    void futureCutoffRejectedEvenWhenIlmManaged() {
        MultiIndexClient client = new MultiIndexClient();
        EsAuditProperties p = props("abc-{yyyyMMdd}", true);
        EsAuditCleaner cleaner = new EsAuditCleaner(client, p, 180, new TemplateEsIndexNameStrategy(p));

        assertThrows(IllegalArgumentException.class,
                () -> cleaner.cleanBefore(System.currentTimeMillis() + 10000L, 10));
    }
}
