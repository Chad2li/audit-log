package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.model.AuditEvent;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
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

class EsIndexStrategyStoreTest {
    private static final long DAY = 86400000L;

    private static final class AdminClient implements EsAuditClient {
        boolean indexExists;
        boolean ilmPolicyExists;
        Runnable beforeBulk;
        RuntimeException putIlmFailure;
        RuntimeException createFailure;
        int createCalls;
        int putTemplateCalls;
        int putIlmCalls;
        int putAliasCalls;
        int putSettingsCalls;
        int indexExistsCalls;
        String lastCreatedIndex;
        String lastCreatedBody;
        String lastTemplateName;
        String lastTemplateBody;
        String lastIlmName;
        String lastIlmBody;
        String lastAliasIndex;
        String lastAlias;
        String lastSettingsIndex;
        String lastSettingsBody;
        final List<String> bulkIndices = new ArrayList<String>();
        final List<List<EsAuditDocument>> bulkDocs = new ArrayList<List<EsAuditDocument>>();
        final List<String> aliasLog = new ArrayList<String>();

        @Override
        public void bulkIndex(String index, List<EsAuditDocument> documents) {
            if (beforeBulk != null) {
                beforeBulk.run();
            }
            bulkIndices.add(index);
            bulkDocs.add(documents);
        }

        @Override
        public long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs) {
            return 0;
        }

        @Override
        public boolean indexExists(String index) {
            indexExistsCalls++;
            return indexExists;
        }

        @Override
        public void createIndex(String index, String createIndexBody) {
            createCalls++;
            if (createFailure != null) {
                throw createFailure;
            }
            lastCreatedIndex = index;
            lastCreatedBody = createIndexBody;
        }

        @Override
        public boolean ilmPolicyExists(String policyName) {
            return ilmPolicyExists;
        }

        @Override
        public void putIlmPolicy(String policyName, String body) {
            putIlmCalls++;
            if (putIlmFailure != null) {
                throw putIlmFailure;
            }
            lastIlmName = policyName;
            lastIlmBody = body;
        }

        @Override
        public void putIndexTemplate(String templateName, String body) {
            putTemplateCalls++;
            lastTemplateName = templateName;
            lastTemplateBody = body;
        }

        @Override
        public void putAlias(String index, String alias) {
            putAliasCalls++;
            lastAliasIndex = index;
            lastAlias = alias;
            aliasLog.add(index + "|" + alias);
        }

        @Override
        public void putIndexSettings(String index, String body) {
            putSettingsCalls++;
            lastSettingsIndex = index;
            lastSettingsBody = body;
        }
    }

    private static long epoch(int year, int month, int day) {
        return LocalDateTime.of(year, month, day, 10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static AuditEvent event(String id, String tenant, long createdAt) {
        AuditEvent event = new AuditEvent();
        event.setEventId(id);
        event.setTenantId(tenant);
        event.setCreatedAt(createdAt);
        return event;
    }

    private static EsAuditProperties properties(String index, boolean autoCreate) {
        EsAuditProperties p = new EsAuditProperties();
        p.setIndex(index);
        p.setAutoCreateIndex(autoCreate);
        return p;
    }

    @Test
    void staticAutoFalseWritesDirectlyIncludingTenantSuffix() {
        AdminClient client = new AdminClient();
        EsAuditProperties p = properties("abc", false);
        EsAuditStore store = new EsAuditStore(client, p);

        store.write(Arrays.asList(event("e1", "", epoch(2026, 12, 19)), event("e2", "t1", epoch(2026, 12, 19))));

        assertEquals(0, client.indexExistsCalls);
        assertEquals(0, client.createCalls);
        assertEquals(0, client.putTemplateCalls);
        assertEquals(0, client.putAliasCalls);
        assertEquals(Arrays.asList("abc", "abc-t1"), client.bulkIndices);
        assertEquals("e1", client.bulkDocs.get(0).get(0).getId());
        assertEquals("e2", client.bulkDocs.get(1).get(0).getId());
    }

    @Test
    void staticAutoTrueCreatesEachTenantIndexOnce() {
        AdminClient client = new AdminClient();
        EsAuditProperties p = properties("abc", true);
        EsAuditStore store = new EsAuditStore(client, p);

        store.write(Collections.singletonList(event("e1", "t1", epoch(2026, 12, 19))));
        store.write(Collections.singletonList(event("e2", "t1", epoch(2026, 12, 20))));
        store.write(Collections.singletonList(event("e3", "", epoch(2026, 12, 19))));

        assertEquals(2, client.createCalls);
        assertEquals(2, client.indexExistsCalls);
        assertEquals(0, client.putTemplateCalls);
        assertEquals(0, client.putAliasCalls);
        assertEquals(0, client.putIlmCalls);
        assertEquals("abc", client.lastCreatedIndex);
        assertEquals(EsAuditMapping.load(), client.lastCreatedBody);
        assertEquals(Arrays.asList("abc-t1", "abc-t1", "abc"), client.bulkIndices);
    }

    @Test
    void dynamicAutoFalseWritesWithoutCreatingAnythingGroupedByIndex() {
        AdminClient client = new AdminClient();
        EsAuditProperties p = properties("abc-{yyyyMMdd}", false);
        EsAuditStore store = new EsAuditStore(client, p);

        store.write(Arrays.asList(
                event("e1", "t1", epoch(2026, 12, 19)),
                event("e2", "t2", epoch(2026, 12, 19)),
                event("e3", "t1", epoch(2026, 12, 19)),
                event("e4", "", epoch(2026, 12, 20)),
                event("e5", "t1", epoch(2026, 12, 20))));

        assertEquals(0, client.indexExistsCalls);
        assertEquals(0, client.createCalls);
        assertEquals(0, client.putTemplateCalls);
        assertEquals(0, client.putAliasCalls);
        assertEquals(0, client.putIlmCalls);
        assertEquals(Arrays.asList("abc-t1-20261219", "abc-t2-20261219", "abc-20261220", "abc-t1-20261220"),
                client.bulkIndices);
        assertEquals(2, client.bulkDocs.get(0).size());
        assertEquals(Arrays.asList("e1", "e3"), Arrays.asList(
                client.bulkDocs.get(0).get(0).getId(), client.bulkDocs.get(0).get(1).getId()));
        assertEquals("e4", client.bulkDocs.get(2).get(0).getId());
    }

    @Test
    void dynamicAutoTrueBootstrapsIlmTemplateAliasAndCachesIndex() {
        AdminClient client = new AdminClient();
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);
        EsAuditStore store = new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 30);

        store.write(Arrays.asList(
                event("e1", "t1", epoch(2026, 12, 19)),
                event("e2", "", epoch(2026, 12, 19))));
        store.write(Collections.singletonList(event("e3", "t1", epoch(2026, 12, 19))));

        assertEquals(1, client.putIlmCalls);
        assertEquals("abc-policy", client.lastIlmName);
        assertTrue(client.lastIlmBody.contains("\"min_age\":\"30d\""), client.lastIlmBody);
        assertEquals(1, client.putTemplateCalls);
        assertEquals("abc-template", client.lastTemplateName);
        assertTrue(client.lastTemplateBody.contains("\"index_patterns\":[\"abc-*\"]"), client.lastTemplateBody);
        assertTrue(client.lastTemplateBody.contains("\"index.lifecycle.name\":\"abc-policy\""),
                client.lastTemplateBody);
        assertTrue(client.lastTemplateBody.contains("\"mappings\":{" ), client.lastTemplateBody);
        assertFalse(client.lastTemplateBody.contains("\"aliases\""), client.lastTemplateBody);

        assertEquals(2, client.createCalls);
        assertEquals(2, client.indexExistsCalls);
        assertEquals(Arrays.asList("abc-t1-20261219|abc--t1", "abc-20261219|abc--"), client.aliasLog);
        assertEquals(0, client.putSettingsCalls);
        assertTrue(client.lastCreatedBody.contains("\"settings\":{\"index.lifecycle.name\":\"abc-policy\"}"),
                client.lastCreatedBody);
        assertTrue(client.lastCreatedBody.contains("\"mappings\":"), client.lastCreatedBody);
        assertTrue(client.lastCreatedBody.contains("\"properties\""), client.lastCreatedBody);
        assertEquals(Arrays.asList("abc-t1-20261219", "abc-20261219", "abc-t1-20261219"), client.bulkIndices);
    }

    @Test
    void dynamicAutoTrueAddsIlmAndAliasToPreExistingIndex() {
        AdminClient client = new AdminClient();
        client.indexExists = true;
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);

        new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 90)
                .write(Collections.singletonList(event("e1", "t1", epoch(2026, 12, 19))));

        assertEquals(0, client.createCalls);
        assertEquals(1, client.putSettingsCalls);
        assertEquals("abc-t1-20261219", client.lastSettingsIndex);
        assertEquals("{\"index.lifecycle.name\":\"abc-policy\"}", client.lastSettingsBody);
        assertEquals("abc--t1", client.lastAlias);
    }

    @Test
    void dynamicAutoTrueWithIlmDisabledSkipsIlmAndUsesLegacyCreateBody() {
        AdminClient client = new AdminClient();
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);
        p.getIlm().setEnabled(false);
        p.getIlm().setPolicyName("ignored-policy");

        new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 90)
                .write(Collections.singletonList(event("e1", "t1", epoch(2026, 12, 19))));

        assertEquals(0, client.putIlmCalls);
        assertEquals(1, client.putTemplateCalls);
        assertFalse(client.lastTemplateBody.contains("index.lifecycle.name"), client.lastTemplateBody);
        assertEquals(EsAuditMapping.load(), client.lastCreatedBody);
        assertFalse(client.lastCreatedBody.contains("index.lifecycle.name"));
        assertEquals("abc--t1", client.lastAlias);
    }

    @Test
    void customPolicyNameAndBodyAreUsed() {
        AdminClient client = new AdminClient();
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);
        p.getIlm().setPolicyName("custom-policy");
        p.getIlm().setPolicyBody("{\"policy\":{\"phases\":{\"delete\":{\"min_age\":\"7d\",\"actions\":{\"delete\":{}}}}}}");

        new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 90)
                .write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));

        assertEquals(1, client.putIlmCalls);
        assertEquals("custom-policy", client.lastIlmName);
        assertEquals("{\"policy\":{\"phases\":{\"delete\":{\"min_age\":\"7d\",\"actions\":{\"delete\":{}}}}}}",
                client.lastIlmBody);
        assertTrue(client.lastTemplateBody.contains("\"index.lifecycle.name\":\"custom-policy\""),
                client.lastTemplateBody);
    }

    @Test
    void existingIlmPolicyIsNotOverwrittenWithoutCustomBody() {
        AdminClient client = new AdminClient();
        client.ilmPolicyExists = true;
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);

        new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 90)
                .write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));

        assertEquals(0, client.putIlmCalls);
        assertEquals(1, client.putTemplateCalls);
    }

    @Test
    void bootstrapFailureRetriesOnNextWrite() {
        AdminClient client = new AdminClient();
        client.putIlmFailure = new EsAuditClientException("ilm boom");
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);
        EsAuditStore store = new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 30);

        assertThrows(EsAuditClientException.class,
                () -> store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19)))));
        assertEquals(0, client.putTemplateCalls);
        assertEquals(0, client.createCalls);

        client.putIlmFailure = null;
        store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));
        assertEquals(2, client.putIlmCalls);
        assertEquals(1, client.putTemplateCalls);
        assertEquals(1, client.createCalls);
    }

    @Test
    void indexCreationFailureRetriesOnNextWrite() {
        AdminClient client = new AdminClient();
        client.createFailure = new EsAuditClientException("create boom");
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);
        EsAuditStore store = new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 30);

        assertThrows(EsAuditClientException.class,
                () -> store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19)))));
        client.createFailure = null;
        store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));

        assertEquals(2, client.createCalls);
        assertEquals(1, client.putTemplateCalls);
        assertEquals(1, client.putAliasCalls);
        assertEquals(1, client.bulkIndices.size());
    }

    @Test
    void bulkFailureEvictsIndexSoRetryRechecksIndex() {
        AdminClient client = new AdminClient();
        final boolean[] failFirst = {true};
        client.beforeBulk = () -> {
            if (failFirst[0]) {
                failFirst[0] = false;
                throw new EsAuditClientException("bulk boom");
            }
        };
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);
        EsAuditStore store = new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 30);

        assertThrows(EsAuditClientException.class,
                () -> store.write(Collections.singletonList(event("e1", "t1", epoch(2026, 12, 19)))));
        assertEquals(1, client.indexExistsCalls);
        assertEquals(1, client.createCalls);

        store.write(Collections.singletonList(event("e1", "t1", epoch(2026, 12, 19))));

        assertEquals(2, client.indexExistsCalls);
        assertEquals(2, client.createCalls);
        assertEquals(2, client.putAliasCalls);
    }

    @Test
    void cacheTtlExpiryRevalidatesIndex() {
        AdminClient client = new AdminClient();
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);
        p.setIndexCacheTtlSeconds(1);
        EsAuditStore store = new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 30);
        // 通过索引已存在时不重复创建、但缓存过期后重新调用 indexExists 来观察 TTL
        client.indexExists = true;
        store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));
        int first = client.indexExistsCalls;
        store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));
        assertEquals(first, client.indexExistsCalls);

        // 触发 TTL 过期：用极短等待确保 >1s
        try {
            Thread.sleep(1100L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));
        assertEquals(first + 1, client.indexExistsCalls);
    }

    @Test
    void ttlZeroRevalidatesEveryWrite() {
        AdminClient client = new AdminClient();
        EsAuditProperties p = properties("abc-{yyyyMMdd}", true);
        p.setIndexCacheTtlSeconds(0);
        EsAuditStore store = new EsAuditStore(client, p, new TemplateEsIndexNameStrategy(p), 30);

        store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));
        store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));

        assertEquals(2, client.indexExistsCalls);
    }

    @Test
    void customStrategyInvalidPatternIsRejected() {
        AdminClient client = new AdminClient();
        EsIndexNameStrategy badPattern = new EsIndexNameStrategy() {
            @Override public String resolve(EsIndexNameContext context) { return "x-20260101"; }
            @Override public boolean dynamic() { return true; }
            @Override public String baseName() { return "x"; }
            @Override public String indexPattern() { return "x-*\";\"}"; }
            @Override public String aliasOf(EsIndexNameContext context, String resolvedIndex) { return "x--"; }
        };
        assertThrows(IllegalArgumentException.class,
                () -> new EsAuditStore(client, properties("x-{yyyyMMdd}", true), badPattern, 30));
    }

    @Test
    void customStrategyMissingMetadataIsRejected() {
        AdminClient client = new AdminClient();
        EsIndexNameStrategy noPattern = new EsIndexNameStrategy() {
            @Override public String resolve(EsIndexNameContext context) { return "x-20260101"; }
            @Override public boolean dynamic() { return true; }
            @Override public String baseName() { return "x"; }
        };
        assertThrows(IllegalArgumentException.class,
                () -> new EsAuditStore(client, properties("x-{yyyyMMdd}", true), noPattern, 30));

        EsIndexNameStrategy noBase = new EsIndexNameStrategy() {
            @Override public String resolve(EsIndexNameContext context) { return "x-20260101"; }
            @Override public boolean dynamic() { return true; }
            @Override public String indexPattern() { return "x-*"; }
            @Override public String aliasOf(EsIndexNameContext context, String resolvedIndex) { return "x"; }
        };
        assertThrows(IllegalArgumentException.class,
                () -> new EsAuditStore(client, properties("x-{yyyyMMdd}", true), noBase, 30));
        // auto=false 时不需要 baseName
        EsAuditStore store = new EsAuditStore(client, properties("x-{yyyyMMdd}", false), noBase, 30);
        store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19))));
        assertEquals(1, client.bulkIndices.size());
    }

    @Test
    void customStrategyMustKeepTenantBoundary() {
        AdminClient client = new AdminClient();
        EsIndexNameStrategy badIndex = new EsIndexNameStrategy() {
            @Override public String resolve(EsIndexNameContext context) { return "x-20260101"; }
            @Override public boolean dynamic() { return true; }
            @Override public String baseName() { return "x"; }
            @Override public String indexPattern() { return "x-*"; }
            @Override public String aliasOf(EsIndexNameContext context, String resolvedIndex) { return "x--"; }
        };
        EsAuditStore store = new EsAuditStore(client, properties("x-{yyyyMMdd}", true), badIndex, 30);
        assertThrows(IllegalArgumentException.class,
                () -> store.write(Collections.singletonList(event("e1", "t1", epoch(2026, 12, 19)))));

        EsIndexNameStrategy badAlias = new EsIndexNameStrategy() {
            @Override public String resolve(EsIndexNameContext context) {
                String tenant = context.getTenantId();
                return tenant.isEmpty() ? "x-20260101" : "x-" + tenant + "-20260101";
            }
            @Override public boolean dynamic() { return true; }
            @Override public String baseName() { return "x"; }
            @Override public String indexPattern() { return "x-*"; }
            @Override public String aliasOf(EsIndexNameContext context, String resolvedIndex) { return "other--"; }
        };
        EsAuditStore store2 = new EsAuditStore(client, properties("x-{yyyyMMdd}", true), badAlias, 30);
        assertThrows(IllegalArgumentException.class,
                () -> store2.write(Collections.singletonList(event("e1", "t1", epoch(2026, 12, 19)))));
        assertEquals(0, client.bulkIndices.size());
    }

    @Test
    void dynamicAutoTrueMissingAliasIsRejected() {
        AdminClient client = new AdminClient();
        EsIndexNameStrategy noAlias = new EsIndexNameStrategy() {
            @Override public String resolve(EsIndexNameContext context) { return "x-20260101"; }
            @Override public boolean dynamic() { return true; }
            @Override public String baseName() { return "x"; }
            @Override public String indexPattern() { return "x-*"; }
        };
        EsAuditStore store = new EsAuditStore(client, properties("x-{yyyyMMdd}", true), noAlias, 30);
        assertThrows(IllegalArgumentException.class,
                () -> store.write(Collections.singletonList(event("e1", "", epoch(2026, 12, 19)))));
    }

    @Test
    void invalidTenantPropagatesBeforeAnyClientCall() {
        AdminClient client = new AdminClient();
        EsAuditStore store = new EsAuditStore(client, properties("abc-{yyyyMMdd}", true));

        assertThrows(IllegalArgumentException.class,
                () -> store.write(Collections.singletonList(event("e1", "Bad Tenant", epoch(2026, 12, 19)))));
        assertEquals(0, client.putTemplateCalls);
        assertEquals(0, client.bulkIndices.size());
    }

    @Test
    void duplicateEventInBatchIsWrittenOncePerGroup() {
        AdminClient client = new AdminClient();
        EsAuditStore store = new EsAuditStore(client, properties("abc-{yyyyMMdd}", false));
        Map<String, Object> extra = new LinkedHashMap<String, Object>();
        extra.put("k", "v");

        store.write(Arrays.asList(event("same", "t1", epoch(2026, 12, 19)),
                event("same", "t1", epoch(2026, 12, 19))));

        assertEquals(1, client.bulkIndices.size());
        assertEquals(2, client.bulkDocs.get(0).size());
    }
}
