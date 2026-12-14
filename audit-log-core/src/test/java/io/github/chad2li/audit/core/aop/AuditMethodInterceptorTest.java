package io.github.chad2li.audit.core.aop;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.engine.AuditEngine;
import io.github.chad2li.audit.core.engine.AuditEventPublisher;
import io.github.chad2li.audit.core.engine.CollectEngine;
import io.github.chad2li.audit.core.engine.RenderEngine;
import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AuditMethodInterceptorTest {
    interface UserService { String updateName(String name); }

    static class UserServiceImpl implements UserService {
        @Override public String updateName(String name) { return "updated:" + name; }
    }

    private AuditEngine engine(List<AuditEvent> events) {
        AuditItem item = new AuditItem();
        item.setId(1L); item.setItemCode("UPDATE"); item.setModule("用户"); item.setPriority(1);
        AuditRule rule = new AuditRule();
        rule.setId(1L); rule.setRuleCode("R1"); rule.setItemId(1L); rule.setPriority(1);
        rule.setTargetType(AuditRule.TargetType.METHOD);
        rule.setConditionJson("{\"classPattern\":\"*UserServiceImpl\",\"methodPattern\":\"update*\"}");
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        final AuditSnapshot snapshot = new DefaultAuditSnapshot(1, Collections.singletonList(rule),
                Collections.<String, List<AuditRule>>emptyMap(), items);
        SnapshotManager manager = new SnapshotManager(Collections.<AuditConfigSource>singletonList(new AuditConfigSource() {
            @Override public String name() { return "test"; }
            @Override public AuditSnapshot load() { return snapshot; }
        }));
        SpelSandbox sandbox = new SpelSandbox();
        AuditContextProvider provider = new AuditContextProvider() {
            @Override public AuditSubject current() { return new AuditSubject(); }
        };
        AuditDispatcher dispatcher = new AuditDispatcher() {
            @Override public void dispatch(AuditEvent event) { events.add(event); }
        };
        return new AuditEngine(manager, new RuleMatcher(), sandbox,
                new CollectEngine(sandbox, Collections.emptyList()), new RenderEngine(sandbox),
                provider, new AuditEventPublisher(dispatcher, DeliveryPolicy.ALWAYS), null);
    }

    @Test
    void proxiesInterfaceMethodAndProducesEvent() {
        List<AuditEvent> events = new ArrayList<AuditEvent>();
        ProxyFactory factory = new ProxyFactory(new UserServiceImpl());
        factory.addAdvice(new AuditMethodInterceptor(engine(events)));
        UserService proxy = (UserService) factory.getProxy();

        assertEquals("updated:张三", proxy.updateName("张三"));
        assertEquals(1, events.size());
        assertEquals("UPDATE", events.get(0).getItemCode());
    }
}
