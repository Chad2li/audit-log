package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DefaultAuditSnapshotTest {
    private AuditRule rule(long id, String code, long itemId, int priority) {
        AuditRule r = new AuditRule();
        r.setId(id); r.setRuleCode(code); r.setItemId(itemId); r.setPriority(priority);
        return r;
    }
    private AuditItem item(long id, String code, int priority) {
        AuditItem i = new AuditItem();
        i.setId(id); i.setItemCode(code); i.setPriority(priority);
        return i;
    }

    @Test
    void tenantRuleOverridesSameRuleCode() {
        AuditRule global = rule(1, "R1", 10, 100);
        AuditRule tenant = rule(2, "R1", 20, 50);
        Map<String, List<AuditRule>> tenantRules = new HashMap<String, List<AuditRule>>();
        tenantRules.put("t1", Collections.singletonList(tenant));
        AuditSnapshot snapshot = new DefaultAuditSnapshot(1, Collections.singletonList(global), tenantRules, Collections.<Long, AuditItem>emptyMap());

        AuditSnapshot t = snapshot.forTenant("t1");
        assertEquals(1, t.defaultRules().size());
        assertEquals(Long.valueOf(20), t.defaultRules().get(0).getItemId());
    }

    @Test
    void tenantItemOverridesSameItemCode() {
        AuditItem global = item(10, "LOGIN", 100);
        AuditItem tenant = item(20, "LOGIN", 10);
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, global);
        items.put(20L, tenant);
        tenant.setTenantId("t1");
        AuditSnapshot snapshot = new DefaultAuditSnapshot(1, Collections.<AuditRule>emptyList(), Collections.<String, List<AuditRule>>emptyMap(), items);

        AuditSnapshot t = snapshot.forTenant("t1");
        assertEquals(2, t.items().size());
        assertEquals(Integer.valueOf(10), t.items().get(10L).getPriority());
        assertEquals(Integer.valueOf(10), t.items().get(20L).getPriority());
    }

    @Test
    void defaultRuleStillResolvesWhenTenantItemUsesAnotherId() {
        AuditItem global = item(10, "LOGIN", 100);
        AuditItem tenant = item(20, "LOGIN", 10);
        tenant.setTenantId("t1");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, global);
        items.put(20L, tenant);
        AuditSnapshot snapshot = new DefaultAuditSnapshot(1,
                Collections.singletonList(rule(1, "R1", 10, 100)),
                Collections.<String, List<AuditRule>>emptyMap(), items);

        AuditSnapshot t = snapshot.forTenant("t1");
        assertEquals(Long.valueOf(10), t.defaultRules().get(0).getItemId());
        assertEquals(Integer.valueOf(10), t.items().get(10L).getPriority());
        assertEquals(Integer.valueOf(10), t.items().get(20L).getPriority());
    }
}
