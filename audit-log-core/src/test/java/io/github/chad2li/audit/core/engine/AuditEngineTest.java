package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditInvocation;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditEngineTest {
    static class User {
        private final String name;
        User(String name) { this.name = name; }
        public String getName() { return name; }
    }

    private AuditItem item(long id, String code, int priority, String title) {
        AuditItem item = new AuditItem();
        item.setId(id); item.setItemCode(code); item.setPriority(priority);
        item.setModule("用户中心"); item.setTitleSpel(title);
        return item;
    }

    private String methodCondition(String condition) {
        return "{\"classPattern\":\"com.demo.UserService\",\"methodPattern\":\"update*\""
                + (condition == null ? "" : ",\"condition\":" + quote(condition)) + "}";
    }

    private AuditRule rule(long id, String code, long itemId, int priority, String condition, String collect) {
        AuditRule rule = new AuditRule();
        rule.setId(id); rule.setRuleCode(code); rule.setItemId(itemId); rule.setPriority(priority);
        rule.setTargetType(AuditRule.TargetType.METHOD);
        rule.setConditionJson(methodCondition(condition));
        rule.setCollectJson(collect);
        return rule;
    }

    private AuditEngine engine(List<AuditRule> rules, Map<Long, AuditItem> items, List<AuditEvent> events) {
        return engine(rules, items, new AuditDispatcher() {
            @Override public void dispatch(AuditEvent event) { events.add(event); }
        });
    }

    private AuditEngine engine(List<AuditRule> rules, Map<Long, AuditItem> items, AuditDispatcher dispatcher) {
        return engine(rules, items, dispatcher, subject());
    }

    private AuditEngine engine(List<AuditRule> rules, Map<Long, AuditItem> items, AuditDispatcher dispatcher,
                               final AuditSubject subject) {
        final AuditSnapshot snapshot = new DefaultAuditSnapshot(
                1, rules, Collections.<String, List<AuditRule>>emptyMap(), items);
        AuditConfigSource source = new AuditConfigSource() {
            @Override public String name() { return "test"; }
            @Override public AuditSnapshot load() { return snapshot; }
        };
        SnapshotManager manager = new SnapshotManager(Collections.singletonList(source));
        SpelSandbox sandbox = new SpelSandbox();
        CollectEngine collect = new CollectEngine(sandbox, Collections.emptyList());
        RenderEngine render = new RenderEngine(sandbox);
        AuditContextProvider provider = new AuditContextProvider() {
            @Override public AuditSubject current() { return subject; }
        };
        AuditEventPublisher publisher = new AuditEventPublisher(dispatcher, DeliveryPolicy.ALWAYS);
        return new AuditEngine(manager, new RuleMatcher(), sandbox, collect, render, provider, publisher, null);
    }

    private AuditSubject subject() {
        AuditSubject subject = new AuditSubject();
        subject.setTenantId("");
        subject.setOperatorName("李四");
        return subject;
    }

    private MethodInfo method() {
        MethodInfo m = new MethodInfo();
        m.setClassName("com.demo.UserService");
        m.setMethodName("updateName");
        m.setReturnTypeName("void");
        return m;
    }

    private AuditInvocation invocation(Object result, Throwable error) {
        return new AuditInvocation() {
            @Override public MethodInfo method() { return AuditEngineTest.this.method(); }
            @Override public Object[] args() { return new Object[]{new User("张三")}; }
            @Override public Object proceed() throws Throwable {
                if (error != null) { throw error; }
                return result;
            }
        };
    }

    @Test
    void producesSingleEventForHighestPriorityItem() throws Throwable {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 100, null));
        items.put(20L, item(20, "B", 10, "#collect.user.name + '登录'"));
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(Arrays.asList(
                rule(1, "RA", 10, 1, null, "{}"),
                rule(2, "RB", 20, 50, null, "{\"user.name\":\"#args[0].name\"}")
        ), items, events);

        engine.intercept(invocation("ok", null));

        assertEquals(1, events.size());
        assertEquals("B", events.get(0).getItemCode());
        assertEquals("张三登录", events.get(0).getTitle());
        assertEquals("用户中心", events.get(0).getModule());
        assertEquals(AuditEvent.TARGET_TYPE_METHOD, events.get(0).getTargetType());
        assertEquals(1, events.get(0).getContentSchemaVersion());
    }

    @Test
    void conditionFalseFallsThroughToNextCandidate() throws Throwable {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 10, null));
        items.put(20L, item(20, "B", 20, null));
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(Arrays.asList(
                rule(1, "RA", 10, 1, "#result == 'no'", "{}"),
                rule(2, "RB", 20, 1, "#result == 'ok'", "{}")
        ), items, events);

        engine.intercept(invocation("ok", null));

        assertEquals(1, events.size());
        assertEquals("B", events.get(0).getItemCode());
    }

    @Test
    void conditionSeesResultErrorAndMethod() throws Throwable {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 10, null));
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(Collections.singletonList(
                rule(1, "RA", 10, 1, "#result == 'ok' && #error == null && #method.methodName == 'updateName'", "{}")),
                items, events);
        engine.intercept(invocation("ok", null));
        assertEquals(1, events.size());

        List<AuditEvent> failedEvents = new ArrayList<AuditEvent>();
        AuditEngine failing = engine(Collections.singletonList(
                rule(1, "RA", 10, 1, "#error != null && #result == null", "{}")), items, failedEvents);
        assertThrows(IllegalStateException.class,
                () -> failing.intercept(invocation(null, new IllegalStateException("boom"))));
        assertEquals(1, failedEvents.size());
        assertEquals(AuditEvent.Status.FAILED, failedEvents.get(0).getStatus());
    }

    @Test
    void businessExceptionStillProducesFailedEventAndIsRethrown() {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 10, null));
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(Collections.singletonList(rule(1, "RA", 10, 1, null, "{}")), items, events);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> engine.intercept(invocation(null, new IllegalStateException("boom"))));
        assertEquals("boom", thrown.getMessage());
        assertEquals(1, events.size());
        assertEquals(AuditEvent.Status.FAILED, events.get(0).getStatus());
    }

    @Test
    void methodTargetKeysAreEvaluatedWithCollect() throws Throwable {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 10, null));
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        String collect = "{\"user.name\":\"#args[0].name\",\"targetKeys\":{"
                + "\"userName\":\"#args[0].name\",\"label\":\"#collect['user']['name'] + '-key'\","
                + "\"ignored\":\"#args[99].name\"}}";
        AuditEngine engine = engine(Collections.singletonList(
                rule(1, "RA", 10, 1, null, collect)), items, events);

        engine.intercept(invocation("ok", null));

        assertEquals(1, events.size());
        Map<String, Object> keys = events.get(0).getTargetKeyJson();
        assertEquals("张三", keys.get("userName"));
        assertEquals("张三-key", keys.get("label"));
        assertTrue(!keys.containsKey("ignored"));
        assertTrue(!events.get(0).getContentJson().containsKey("targetKeys"));
    }

    @Test
    void dbRulesAreIgnoredByMethodEngine() throws Throwable {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 10, null));
        AuditRule db = rule(1, "RA", 10, 1, null, "{}");
        db.setTargetType(AuditRule.TargetType.DB);
        db.setConditionJson("{\"table\":\"t_user\"}");
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(Collections.singletonList(db), items, events);

        engine.intercept(invocation("ok", null));

        assertEquals(0, events.size());
    }

    @Test
    void dispatcherFailureDoesNotChangeBusinessResult() throws Throwable {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 10, null));
        AuditEngine engine = engine(Collections.singletonList(rule(1, "RA", 10, 1, null, "{}")), items,
                new AuditDispatcher() {
                    @Override public void dispatch(AuditEvent event) {
                        throw new IllegalStateException("storage down");
                    }
                });

        assertEquals("ok", engine.intercept(invocation("ok", null)));
    }

    @Test
    void renderOutputIsTruncatedToColumnLimits() throws Throwable {
        AuditItem item = item(10, "A", 10, "'" + repeat('a', 600) + "'");
        item.setContentSpel("'" + repeat('b', 5000) + "'");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(Collections.singletonList(rule(1, "RA", 10, 1, null, "{}")), items, events);

        engine.intercept(invocation("ok", null));

        assertEquals(512, events.get(0).getTitle().length());
        assertEquals(4096, events.get(0).getContent().length());
    }

    @Test
    void eventMetadataIsTruncatedToColumnLimits() throws Throwable {
        AuditItem item = item(10, repeat('i', 200), 10, null);
        item.setModule(repeat('m', 200));
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item);
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditSubject subject = new AuditSubject();
        subject.setTenantId(repeat('t', 200));
        subject.setOperatorId(repeat('o', 200));
        subject.setOperatorName(repeat('n', 300));
        subject.setTraceId(repeat('x', 200));
        subject.setRequestId(repeat('q', 200));
        subject.setIp(repeat('p', 200));
        AuditEngine engine = engine(Collections.singletonList(rule(1, repeat('r', 300), 10, 1, null, "{}")),
                items, new AuditDispatcher() {
                    @Override public void dispatch(AuditEvent event) { events.add(event); }
                }, subject);

        engine.intercept(invocation("ok", null));

        AuditEvent event = events.get(0);
        assertEquals(64, event.getTenantId().length());
        assertEquals(64, event.getItemCode().length());
        assertEquals(128, event.getRuleCode().length());
        assertEquals(64, event.getModule().length());
        assertEquals(64, event.getOperatorId().length());
        assertEquals(128, event.getOperatorName().length());
        assertEquals(64, event.getTraceId().length());
        assertEquals(64, event.getRequestId().length());
        assertEquals(64, event.getIp().length());
    }

    @Test
    void nullTenantBecomesEmptyStringForNotNullColumn() throws Throwable {
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(10L, item(10, "A", 10, null));
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        AuditEngine engine = engine(Collections.singletonList(rule(1, "RA", 10, 1, null, "{}")), items,
                new AuditDispatcher() {
                    @Override public void dispatch(AuditEvent event) { events.add(event); }
                }, new AuditSubject());

        engine.intercept(invocation("ok", null));

        assertEquals("", events.get(0).getTenantId());
        assertNull(events.get(0).getErrorType());
    }

    private String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private String repeat(char c, int count) {
        StringBuilder value = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            value.append(c);
        }
        return value.toString();
    }
}
