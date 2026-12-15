package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.spel.SpelSandbox;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CollectEngineTest {
    private final CollectEngine engine = new CollectEngine(new SpelSandbox(), Collections.emptyList());

    static class User {
        private final String name;
        User(String name) { this.name = name; }
        public String getName() { return name; }
    }

    @Test
    void expandsDottedPathsAndSupportsCollectSelfReference() {
        CollectContext context = new CollectContext();
        context.setArgs(new Object[]{new User("张三")});
        context.setResult(18);

        Map<String, Object> result = engine.collect(
                "{\"user.name\":\"#args[0].name\",\"copy\":\"#collect['user']['name'] + '-copy'\"}", context);

        assertEquals("张三", ((Map<?, ?>) result.get("user")).get("name"));
        assertEquals("张三-copy", result.get("copy"));
    }

    @Test
    void targetKeysAreExcludedFromContentAndEvaluatedAfterCollect() {
        CollectContext context = new CollectContext();
        context.setArgs(new Object[]{new User("张三")});
        context.setResult(18);

        String collect = "{\"user.name\":\"#args[0].name\",\"targetKeys\":{"
                + "\"name\":\"#args[0].name\",\"fromCollect\":\"#collect['user']['name']\","
                + "\"failed\":\"#args[5].name\"}}";
        Map<String, Object> result = engine.collect(collect, context);
        Map<String, Object> keys = engine.targetKeys(collect, context, result);

        assertFalse(result.containsKey("targetKeys"));
        assertEquals("张三", keys.get("name"));
        assertEquals("张三", keys.get("fromCollect"));
        assertFalse(keys.containsKey("failed"));
    }

    @Test
    void targetKeysCanSeeResultAndError() {
        CollectContext context = new CollectContext();
        context.setResult(42);
        context.setArgs(new Object[0]);
        String collect = "{\"targetKeys\":{\"rid\":\"#result\",\"err\":\"#error != null\"}}";
        Map<String, Object> keys = engine.targetKeys(collect, context, engine.collect(collect, context));
        assertEquals(42, keys.get("rid"));
        assertEquals(Boolean.FALSE, keys.get("err"));
    }

    @Test
    void badFieldBecomesNullAndRecordsError() {
        CollectContext context = new CollectContext();
        Map<String, Object> result = engine.collect("{\"x\":\"#args[0].missing\"}", context);
        assertTrue(result.containsKey("x"));
        assertNull(result.get("x"));
        assertNotNull(result.get("_meta"));
    }

    @Test
    void invalidCollectJsonReturnsMetaError() {
        CollectContext context = new CollectContext();
        Map<String, Object> result = engine.collect("not-json", context);
        assertNotNull(result.get("_meta"));
    }

    @Test
    void collectorArgumentsRespectNestedCallsAndStringCommas() {
        final List<Object> captured = new java.util.ArrayList<Object>();
        io.github.chad2li.audit.core.spi.AuditCollector collector =
                new io.github.chad2li.audit.core.spi.AuditCollector() {
                    @Override public String key() { return "join"; }
                    @Override public Object collect(CollectContext c) { return null; }
                    @Override public Object collect(CollectContext c, Object[] args) {
                        captured.add(args.length);
                        for (Object arg : args) {
                            captured.add(arg);
                        }
                        return "ok";
                    }
                };
        CollectEngine withCollector = new CollectEngine(new SpelSandbox(), Collections.singletonList(collector));
        CollectContext context = new CollectContext();
        context.setArgs(new Object[]{new User("张三")});
        context.setResult(3);

        Map<String, Object> result = withCollector.collect(
                "{\"v\":\"#collector.join(#args[0].name, 'a,b', {'x','y'})\"}", context);

        assertEquals("ok", result.get("v"));
        assertNull(result.get("_meta"));
        assertEquals(3, captured.get(0));
        assertEquals("张三", captured.get(1));
        assertEquals("a,b", captured.get(2));
        assertEquals(2, ((java.util.List<?>) captured.get(3)).size());
    }
}
