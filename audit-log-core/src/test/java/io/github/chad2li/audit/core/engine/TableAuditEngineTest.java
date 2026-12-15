package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.match.DbRuleMatcher;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableAuditEngineTest {
    private AuditItem item(long id, String code, int priority, String title, String content) {
        AuditItem item = new AuditItem();
        item.setId(id); item.setItemCode(code); item.setPriority(priority);
        item.setModule("用户中心"); item.setTitleSpel(title); item.setContentSpel(content);
        item.setEnabled(true);
        return item;
    }

    private AuditRule dbRule(long id, String code, long itemId, int priority, String conditionJson,
                             String collectJson) {
        AuditRule rule = new AuditRule();
        rule.setId(id); rule.setRuleCode(code); rule.setItemId(itemId); rule.setPriority(priority);
        rule.setTargetType(AuditRule.TargetType.DB); rule.setEnabled(true);
        rule.setConditionJson(conditionJson); rule.setCollectJson(collectJson);
        return rule;
    }

    private TableAuditEngine engine(List<AuditRule> rules, Map<Long, AuditItem> items,
                                    final List<AuditEvent> events, final List<String> metricNames) {
        final AuditSnapshot snapshot = new DefaultAuditSnapshot(1L, rules,
                Collections.<String, List<AuditRule>>emptyMap(), items);
        SnapshotManager manager = new SnapshotManager(Collections.<AuditConfigSource>singletonList(
                new AuditConfigSource() {
                    @Override public String name() { return "test"; }
                    @Override public AuditSnapshot load() { return snapshot; }
                }));
        SpelSandbox sandbox = new SpelSandbox();
        AuditContextProvider provider = new AuditContextProvider() {
            @Override public AuditSubject current() {
                AuditSubject subject = new AuditSubject();
                subject.setTenantId("");
                subject.setOperatorName("张三");
                return subject;
            }
        };
        AuditEventPublisher publisher = new AuditEventPublisher(new AuditDispatcher() {
            @Override public void dispatch(AuditEvent event) { events.add(event); }
        }, DeliveryPolicy.ALWAYS);
        AuditMetrics metrics = null;
        if (metricNames != null) {
            metrics = new AuditMetrics() {
                @Override public void increment(String name) { metricNames.add(name); }
            };
        }
        return new TableAuditEngine(manager, new DbRuleMatcher(16, 100), sandbox,
                new RenderEngine(sandbox, metrics), provider, publisher, metrics);
    }

    private Map<String, Object> row(Object... values) {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < values.length; i += 2) {
            row.put(String.valueOf(values[i]), values[i + 1]);
        }
        return row;
    }

    @Test
    void inactiveWithoutEnabledDbRules() {
        AuditItem item = item(1, "A", 1, null, null);
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        TableAuditEngine engine = engine(Collections.singletonList(
                dbRule(1, "R1", 1, 1, "{\"table\":\"t_user\"}", "{}")), items, events, null);
        assertTrue(engine.isActive());
        assertNull(engine.plan("t_other", "UPDATE"));

        AuditItem disabled = item(2, "B", 1, null, null);
        Map<Long, AuditItem> disabledItems = new HashMap<Long, AuditItem>();
        disabledItems.put(2L, disabled);
        AuditRule disabledRule = dbRule(1, "R1", 2, 1, "{\"table\":\"t_user\"}", "{}");
        disabledRule.setEnabled(false);
        TableAuditEngine inactive = engine(Collections.singletonList(
                disabledRule), disabledItems, events, null);
        assertFalse(inactive.isActive());
    }

    @Test
    void buildsUpdateEventWithFilteredContentAndLatestTargetKeys() {
        AuditItem item = item(1, "USER_CHANGE", 10, "'用户变更'",
                "'用户：' + (#collect['update']['name'] ?: #collect['original']['name'])");
        AuditRule rule = dbRule(1, "R1", 1, 1, "{\"table\":\"t_user\"}",
                "{\"includeColumns\":[\"id\",\"name\",\"status\"],\"ignoreColumns\":[\"status\"],"
                        + "\"primaryKey\":\"id\",\"targetKeys\":[\"id\",\"user_code\"]}");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        List<String> metrics = new ArrayList<String>();
        TableAuditEngine engine = engine(Collections.singletonList(rule), items, events, metrics);

        DbPlan plan = engine.plan("t_user", "UPDATE");
        assertEquals(101, plan.getFetchLimit());
        Map<String, Object> original = row("id", 1L, "name", "张三", "status", "A", "user_code", "U1");
        Map<String, Object> updated = row("id", 1L, "name", "张三", "status", "B", "user_code", "U1");
        Map<String, Object> changed = row("status", "B");
        engine.publish(plan, Collections.singletonList(
                new DbRowChange("t_user", "UPDATE", original, updated, changed)), 1, System.currentTimeMillis());

        assertEquals(1, events.size());
        AuditEvent event = events.get(0);
        assertEquals(AuditEvent.TARGET_TYPE_DB, event.getTargetType());
        assertEquals(2, event.getContentSchemaVersion());
        assertEquals("用户变更", event.getTitle());
        assertEquals("用户：张三", event.getContent());
        assertEquals("t_user", event.getContentJson().get("table"));
        assertEquals("UPDATE", event.getContentJson().get("operation"));
        Map<?, ?> contentOriginal = (Map<?, ?>) event.getContentJson().get("original");
        assertEquals("张三", contentOriginal.get("name"));
        assertFalse(contentOriginal.containsKey("status"));
        Map<?, ?> contentUpdate = (Map<?, ?>) event.getContentJson().get("update");
        assertFalse(contentUpdate.containsKey("status"));
        assertTrue(contentUpdate.isEmpty());
        Map<String, Object> keys = event.getTargetKeyJson();
        assertEquals(1L, keys.get("id"));
        assertEquals("U1", keys.get("user_code"));
        assertTrue(metrics.contains("audit.db.row.emitted"));
        assertTrue(metrics.contains("audit.db.statement.candidates"));
    }

    @Test
    void insertAndDeleteContentShapes() {
        AuditItem item = item(1, "ORDER", 1, null, null);
        AuditRule rule = dbRule(1, "R1", 1, 1, "{\"table\":\"t_order\"}",
                "{\"includeColumns\":[\"id\",\"order_no\",\"amount\"],\"targetKeys\":[\"id\",\"order_no\"]}");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        TableAuditEngine engine = engine(Collections.singletonList(rule), items, events, null);

        DbPlan insertPlan = engine.plan("t_order", "INSERT");
        engine.publish(insertPlan, Collections.singletonList(new DbRowChange("t_order", "INSERT",
                Collections.<String, Object>emptyMap(),
                row("id", 2L, "order_no", "O2", "amount", 10, "status", "NEW"),
                row("id", 2L, "order_no", "O2", "amount", 10, "status", "NEW"))), 1, System.currentTimeMillis());
        assertEquals(1, events.size());
        Map<?, ?> insertContent = events.get(0).getContentJson();
        assertTrue(((Map<?, ?>) insertContent.get("original")).isEmpty());
        assertEquals("O2", ((Map<?, ?>) insertContent.get("update")).get("order_no"));
        assertEquals("O2", events.get(0).getTargetKeyJson().get("order_no"));

        events.clear();
        DbPlan deletePlan = engine.plan("t_order", "DELETE");
        engine.publish(deletePlan, Collections.singletonList(new DbRowChange("t_order", "DELETE",
                row("id", 2L, "order_no", "O2", "amount", 10, "status", "NEW"),
                Collections.<String, Object>emptyMap(),
                Collections.<String, Object>emptyMap())), 1, System.currentTimeMillis());
        Map<?, ?> deleteContent = events.get(0).getContentJson();
        assertEquals("O2", ((Map<?, ?>) deleteContent.get("original")).get("order_no"));
        assertTrue(((Map<?, ?>) deleteContent.get("update")).isEmpty());
        assertEquals(2L, events.get(0).getTargetKeyJson().get("id"));
        assertEquals("O2", events.get(0).getTargetKeyJson().get("order_no"));
    }

    @Test
    void conditionFiltersRowsAndFirstPassingCandidateWins() {
        AuditItem first = item(10, "A", 10, null, null);
        AuditItem second = item(20, "B", 20, null, null);
        AuditRule ruleA = dbRule(1, "RA", 10, 1,
                "{\"table\":\"t_user\",\"condition\":\"#changed['status'] == 'ACTIVE'\"}", "{}");
        AuditRule ruleB = dbRule(2, "RB", 20, 1, "{\"table\":\"t_user\"}", "{}");
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        items.put(10L, first);
        items.put(20L, second);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        List<String> metrics = new ArrayList<String>();
        TableAuditEngine engine = engine(Arrays.asList(ruleA, ruleB), items, events, metrics);

        DbPlan plan = engine.plan("t_user", "UPDATE");
        DbRowChange row1 = new DbRowChange("t_user", "UPDATE",
                row("id", 1), row("id", 1, "status", "ACTIVE"), row("status", "ACTIVE"));
        DbRowChange row2 = new DbRowChange("t_user", "UPDATE",
                row("id", 2), row("id", 2, "status", "LOCKED"), row("status", "LOCKED"));
        engine.publish(plan, Arrays.asList(row1, row2), 2, System.currentTimeMillis());

        assertEquals(2, events.size());
        assertEquals("A", events.get(0).getItemCode());
        assertEquals("B", events.get(1).getItemCode());
    }

    @Test
    void maxRowsKeepsFirstRowsAndEmitsSingleOverflowEvent() {
        AuditItem item = item(1, "USER", 1, "'%s'",
                "'rows:' + (#collect['truncated'] ? #collect['rowCount'] : #collect['update']['name'])");
        AuditRule rule = dbRule(1, "R1", 1, 1, "{\"table\":\"t_user\"}",
                "{\"maxRows\":3,\"primaryKey\":\"id\",\"targetKeys\":[\"id\"]}");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        List<String> metrics = new ArrayList<String>();
        TableAuditEngine engine = engine(Collections.singletonList(rule), items, events, metrics);

        DbPlan plan = engine.plan("t_user", "UPDATE");
        assertEquals(4, plan.getFetchLimit());
        List<DbRowChange> rows = new ArrayList<DbRowChange>();
        for (int i = 1; i <= 4; i++) {
            rows.add(new DbRowChange("t_user", "UPDATE",
                    row("id", i, "name", "old" + i),
                    row("id", i, "name", "new" + i),
                    row("name", "new" + i)));
        }
        engine.publish(plan, rows, 5, System.currentTimeMillis());

        assertEquals(4, events.size());
        for (int i = 0; i < 3; i++) {
            assertEquals("new" + (i + 1), ((Map<?, ?>) events.get(i).getContentJson()
                    .get("update")).get("name"));
            assertEquals(i + 1, events.get(i).getTargetKeyJson().get("id"));
        }
        AuditEvent overflow = events.get(3);
        assertEquals(Boolean.TRUE, overflow.getContentJson().get("truncated"));
        assertEquals(5, overflow.getContentJson().get("rowCount"));
        assertEquals(3, overflow.getContentJson().get("recordedRows"));
        assertTrue(overflow.getTargetKeyJson().isEmpty());
        assertTrue(metrics.contains("audit.db.truncated"));
    }

    @Test
    void noOverflowWhenConditionFiltersAndNoCandidateFillsQuota() {
        AuditItem item = item(1, "USER", 1, null, null);
        AuditRule rule = dbRule(1, "R1", 1, 1,
                "{\"table\":\"t_user\",\"condition\":\"#changed['status'] == 'YES'\"}",
                "{\"maxRows\":2}");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        List<String> metrics = new ArrayList<String>();
        TableAuditEngine engine = engine(Collections.singletonList(rule), items, events, metrics);
        DbPlan plan = engine.plan("t_user", "UPDATE");
        List<DbRowChange> rows = new ArrayList<DbRowChange>();
        for (int i = 0; i < 3; i++) {
            rows.add(new DbRowChange("t_user", "UPDATE",
                    row("id", i), row("id", i, "status", "NO"), row("status", "NO")));
        }
        engine.publish(plan, rows, 10, System.currentTimeMillis());
        assertEquals(0, events.size());
        assertTrue(metrics.contains("audit.db.row.filtered"));
    }

    @Test
    void conditionFilteredRowsAtMaxRowsBoundaryDoNotEmitOverflow() {
        AuditItem item = item(1, "USER", 1, null, null);
        AuditRule rule = dbRule(1, "R1", 1, 1,
                "{\"table\":\"t_user\",\"condition\":\"#changed['status'] == 'YES'\"}",
                "{\"maxRows\":2}");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        List<String> metrics = new ArrayList<String>();
        TableAuditEngine engine = engine(Collections.singletonList(rule), items, events, metrics);
        DbPlan plan = engine.plan("t_user", "UPDATE");

        List<DbRowChange> rows = new ArrayList<DbRowChange>();
        rows.add(new DbRowChange("t_user", "UPDATE",
                row("id", 1), row("id", 1, "status", "NO"), row("status", "NO")));
        rows.add(new DbRowChange("t_user", "UPDATE",
                row("id", 2), row("id", 2, "status", "YES"), row("status", "YES")));
        rows.add(new DbRowChange("t_user", "UPDATE",
                row("id", 3), row("id", 3, "status", "YES"), row("status", "YES")));
        engine.publish(plan, rows, 3, System.currentTimeMillis());

        assertEquals(2, events.size());
        for (AuditEvent event : events) {
            assertFalse(event.getContentJson().containsKey("truncated"));
        }
        assertFalse(metrics.contains("audit.db.truncated"));
    }
}
