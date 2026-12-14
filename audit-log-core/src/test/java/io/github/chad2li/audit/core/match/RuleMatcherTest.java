package io.github.chad2li.audit.core.match;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleMatcherTest {
    private final RuleMatcher matcher = new RuleMatcher();

    private AuditRule r(long id, String code, long itemId, int priority) {
        AuditRule rule = new AuditRule();
        rule.setId(id); rule.setRuleCode(code); rule.setItemId(itemId); rule.setPriority(priority);
        rule.setTargetType(AuditRule.TargetType.METHOD);
        rule.setConditionJson("{\"classPattern\":\"com.demo.*Service\",\"methodPattern\":\"update*\"}");
        return rule;
    }
    private AuditItem i(long id, String code, int priority) {
        AuditItem item = new AuditItem();
        item.setId(id); item.setItemCode(code); item.setPriority(priority);
        return item;
    }
    private MethodInfo method() {
        MethodInfo m = new MethodInfo();
        m.setClassName("com.demo.UserService");
        m.setMethodName("updateName");
        m.setReturnTypeName("void");
        return m;
    }
    private AuditSnapshot snapshot(List<AuditRule> rules, Map<Long, AuditItem> items) {
        return new DefaultAuditSnapshot(1, rules, Collections.<String, List<AuditRule>>emptyMap(), items);
    }

    @Test
    void picksOneRulePerItemThenOneItemByPriority() {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, i(10, "A", 100));
        items.put(20L, i(20, "B", 10));
        AuditSnapshot s = snapshot(Arrays.asList(r(1, "R1", 10, 100), r(2, "R2", 10, 1), r(3, "R3", 20, 50)), items);

        List<SelectedRule> result = matcher.candidates(s, "", method());
        assertEquals(2, result.size());
        assertEquals("B", result.get(0).item().getItemCode());
        assertEquals("R3", result.get(0).rule().getRuleCode());
        assertEquals("R2", result.get(1).rule().getRuleCode());
    }

    @Test
    void nonMatchingOrExcludedReturnsEmpty() {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, i(10, "A", 100));
        AuditRule excluded = r(1, "R1", 10, 1);
        excluded.setConditionJson("{\"classPattern\":\"com.demo.*Service\",\"methodPattern\":\"update*\","
                + "\"excludePattern\":\"update*\"}");
        assertTrue(matcher.candidates(snapshot(Collections.singletonList(excluded), items), "", method()).isEmpty());
    }
}
