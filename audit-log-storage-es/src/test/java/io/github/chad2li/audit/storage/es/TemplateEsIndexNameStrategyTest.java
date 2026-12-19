package io.github.chad2li.audit.storage.es;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemplateEsIndexNameStrategyTest {
    private static final long CREATED_AT = LocalDateTime.of(2026, 12, 19, 15, 30, 45)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();

    private static String resolve(String template, String tenant) {
        TemplateEsIndexNameStrategy strategy = new TemplateEsIndexNameStrategy(template);
        return strategy.resolve(new EsIndexNameContext(template, tenant, CREATED_AT));
    }

    @Test
    void rendersDateTokens() {
        assertEquals("abc-20261219", resolve("abc-{yyyyMMdd}", ""));
        assertEquals("abc-202612", resolve("abc-{yyyyMM}", ""));
        assertEquals("abc-2026q4", resolve("abc-{yyyyQ}", ""));
        assertEquals("abc-20264", resolve("abc-{yyyyq}", ""));
        assertEquals("abc-2026", resolve("abc-{yyyy}", ""));
        assertEquals("abc-26-12-19-15-30-45", resolve("abc-{yy}-{MM}-{dd}-{HH}-{mm}-{ss}", ""));
        assertEquals("abc-20261219-log", resolve("abc-{yyyyMMdd}-log", ""));
        assertEquals("abc_20261219", resolve("abc_{yyyyMMdd}", ""));
        assertEquals("abc.20261219", resolve("abc.{yyyyMMdd}", ""));
    }

    @Test
    void injectsTenantBetweenBaseAndDate() {
        assertEquals("abc-t1-20261219", resolve("abc-{yyyyMMdd}", "t1"));
        assertEquals("abc-t.1-20261219", resolve("abc-{yyyyMMdd}", "t.1"));
        assertEquals("abc-t1-20261219-20261219", resolve("abc-{yyyyMMdd}", "t1-20261219"));
        assertEquals("abc_t1_20261219", resolve("abc_{yyyyMMdd}", "t1"));
        assertEquals("abc.t1.20261219", resolve("abc.{yyyyMMdd}", "t1"));
        assertEquals("abc-t1", resolve("abc", "t1"));
        assertEquals("abc", resolve("abc", ""));
    }

    @Test
    void nullTenantMeansNoTenant() {
        TemplateEsIndexNameStrategy strategy = new TemplateEsIndexNameStrategy("abc-{yyyyMMdd}");
        assertEquals("abc-20261219", strategy.resolve(new EsIndexNameContext("abc-{yyyyMMdd}", null, CREATED_AT)));
    }

    @Test
    void aliasUsesDoubleSeparator() {
        TemplateEsIndexNameStrategy strategy = new TemplateEsIndexNameStrategy("abc-{yyyyMMdd}");
        assertEquals("abc--", strategy.aliasOf(new EsIndexNameContext("abc-{yyyyMMdd}", "", CREATED_AT),
                "abc-20261219"));
        assertEquals("abc--t1", strategy.aliasOf(new EsIndexNameContext("abc-{yyyyMMdd}", "t1", CREATED_AT),
                "abc-t1-20261219"));
        assertEquals("abc--t.1", strategy.aliasOf(new EsIndexNameContext("abc-{yyyyMMdd}", "t.1", CREATED_AT),
                "abc-t.1-20261219"));
        assertNull(new TemplateEsIndexNameStrategy("abc").aliasOf(
                new EsIndexNameContext("abc", "t1", CREATED_AT), "abc-t1"));
    }

    @Test
    void exposesDynamicMetadata() {
        TemplateEsIndexNameStrategy dynamic = new TemplateEsIndexNameStrategy("abc-{yyyyMMdd}");
        assertTrue(dynamic.dynamic());
        assertEquals("abc", dynamic.baseName());
        assertEquals("abc-*", dynamic.indexPattern());

        TemplateEsIndexNameStrategy staticStrategy = new TemplateEsIndexNameStrategy("abc");
        assertFalse(staticStrategy.dynamic());
        assertEquals("abc", staticStrategy.baseName());
        assertNull(staticStrategy.indexPattern());
    }

    @Test
    void rejectsInvalidTemplates() {
        String[] invalid = {
                "{yyyyMMdd}",
                "abc{yyyyMMdd}",
                "abc-{}",
                "abc-{yyyy",
                "abc-yyyy}",
                "abc-{YYYY}",
                "abc-{yyyy-MM}",
                "Abc-{yyyyMMdd}",
                "abc-{yyyyMMdd}-Bad",
                ""
        };
        for (String template : invalid) {
            assertThrows(IllegalArgumentException.class, () -> new TemplateEsIndexNameStrategy(template), template);
        }
    }

    @Test
    void rejectsInvalidTenants() {
        String[] invalid = {"T1", "t 1", "_t1", "-t1", "t/1", "t*1", "t#1"};
        for (String tenant : invalid) {
            TemplateEsIndexNameStrategy strategy = new TemplateEsIndexNameStrategy("abc-{yyyyMMdd}");
            assertThrows(IllegalArgumentException.class,
                    () -> strategy.resolve(new EsIndexNameContext("abc-{yyyyMMdd}", tenant, CREATED_AT)), tenant);
            assertThrows(IllegalArgumentException.class,
                    () -> strategy.aliasOf(new EsIndexNameContext("abc-{yyyyMMdd}", tenant, CREATED_AT),
                            "abc-t1-20261219"), tenant);
        }
    }

    @Test
    void rejectsRenderedNameOverLimit() {
        StringBuilder tenant = new StringBuilder();
        for (int i = 0; i < 250; i++) {
            tenant.append('a');
        }
        assertThrows(IllegalArgumentException.class,
                () -> resolve("abc-{yyyyMMdd}", tenant.toString()));
    }

    @Test
    void tenantBoundaryCheckAllowsDelimitersInTenant() {
        assertTrue(EsIndexNames.containsTenantBoundary("abc-t.1-20261219", "t.1"));
        assertTrue(EsIndexNames.containsTenantBoundary("abc-t1-20261219", "t1"));
        assertTrue(EsIndexNames.containsTenantBoundary("t1", "t1"));
        assertTrue(EsIndexNames.containsTenantBoundary("abc", ""));
        assertFalse(EsIndexNames.containsTenantBoundary("abc-xt1-20261219", "t1"));
        assertFalse(EsIndexNames.containsTenantBoundary("abc-t1x-20261219", "t1"));
        assertFalse(EsIndexNames.containsTenantBoundary("abc-t1-20261219", "t.1"));
    }

    @Test
    void validatesEtcNameRules() {
        assertTrue(EsIndexNames.isValidIndexName("audit_log-2026.12"));
        assertFalse(EsIndexNames.isValidIndexName("_audit"));
        assertFalse(EsIndexNames.isValidIndexName("-audit"));
        assertFalse(EsIndexNames.isValidIndexName("."));
        assertFalse(EsIndexNames.isValidIndexName(".."));
        assertFalse(EsIndexNames.isValidIndexName("Audit"));
    }
}
