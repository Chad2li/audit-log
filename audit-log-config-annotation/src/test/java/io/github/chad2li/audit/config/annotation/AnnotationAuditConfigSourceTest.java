package io.github.chad2li.audit.config.annotation;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AnnotationAuditConfigSourceTest {
    static class UserService {
        @AuditLog(itemCode = "USER_UPDATE", module = "用户中心", title = "#collect.name + '更新'",
                content = "#collect.name", collect = "{\"name\":\"#args[0]\"}",
                condition = "#args[0] != null", itemPriority = 5, priority = 10)
        public void update(String name) { }

        public void noAudit() { }
    }

    static class OverloadedService {
        @AuditLog(itemCode = "BY_ID")
        public void update(Long id) { }

        @AuditLog(itemCode = "BY_NAME")
        public void update(String name) { }
    }

    static class VariantService {
        @AuditLog(itemCode = "USER_UPDATE", module = "用户中心", title = "#collect.name + '变更'",
                content = "#collect.name", collect = "{\"name\":\"#args[0]\"}",
                condition = "#args[0] != null", itemPriority = 5, priority = 10)
        public void update(String name) { }
    }

    static class CollectVariantService {
        @AuditLog(itemCode = "USER_UPDATE", module = "用户中心", title = "#collect.name + '更新'",
                content = "#collect.name", collect = "{\"name\":\"#args[0]\",\"len\":1}",
                condition = "#args[0] != null", itemPriority = 5, priority = 10)
        public void update(String name) { }
    }

    static class ConditionVariantService {
        @AuditLog(itemCode = "USER_UPDATE", module = "用户中心", title = "#collect.name + '更新'",
                content = "#collect.name", collect = "{\"name\":\"#args[0]\"}",
                condition = "#args[0] != ''", itemPriority = 5, priority = 10)
        public void update(String name) { }
    }

    static class PriorityVariantService {
        @AuditLog(itemCode = "USER_UPDATE", module = "用户中心", title = "#collect.name + '更新'",
                content = "#collect.name", collect = "{\"name\":\"#args[0]\"}",
                condition = "#args[0] != null", itemPriority = 6, priority = 10)
        public void update(String name) { }
    }

    @Test
    void revisionsAreStableForUnchangedAnnotations() {
        AnnotationAuditConfigSource source = new AnnotationAuditConfigSource(new UserService());
        AuditSnapshot first = source.load();
        AuditSnapshot second = source.load();

        assertEquals(first.revision(), second.revision());
        assertEquals(first.items().values().iterator().next().getRevision(),
                second.items().values().iterator().next().getRevision());
        assertEquals(first.defaultRules().get(0).getRevision(),
                second.defaultRules().get(0).getRevision());

        AuditSnapshot otherInstance = new AnnotationAuditConfigSource(new UserService()).load();
        assertEquals(first.revision(), otherInstance.revision());
        assertEquals(first.items().values().iterator().next().getRevision(),
                otherInstance.items().values().iterator().next().getRevision());
    }

    @Test
    void revisionChangesWhenAnyBehaviorFieldChanges() {
        long baseItem = itemRevision(new UserService());
        long baseRule = ruleRevision(new UserService());

        // 条目字段：title / itemPriority
        assertNotEquals(baseItem, itemRevision(new VariantService()));
        assertNotEquals(baseItem, itemRevision(new PriorityVariantService()));

        // 规则字段：collectJson / condition / priority
        assertNotEquals(baseRule, ruleRevision(new CollectVariantService()));
        assertNotEquals(baseRule, ruleRevision(new ConditionVariantService()));
        assertNotEquals(baseRule, ruleRevision(new PriorityVariantService()));
    }

    private long itemRevision(Object bean) {
        return new AnnotationAuditConfigSource(bean).load().items().values().iterator().next().getRevision();
    }

    private long ruleRevision(Object bean) {
        return new AnnotationAuditConfigSource(bean).load().defaultRules().get(0).getRevision();
    }

    @Test
    void buildsItemAndRuleFromAnnotation() {
        AuditSnapshot snapshot = new AnnotationAuditConfigSource(new UserService()).load();
        assertEquals(1, snapshot.defaultRules().size());
        assertEquals(1, snapshot.items().size());

        AuditRule rule = snapshot.defaultRules().get(0);
        assertEquals("USER_UPDATE", snapshot.items().get(rule.getItemId()).getItemCode());
        assertEquals(Integer.valueOf(10), Integer.valueOf(rule.getPriority()));
        io.github.chad2li.audit.core.model.MethodRuleConfig config =
                io.github.chad2li.audit.core.config.RuleConfigParser.parseMethod(rule);
        assertEquals("#args[0] != null", config.getCondition());
        assertEquals("io.github.chad2li.audit.config.annotation.AnnotationAuditConfigSourceTest$UserService", config.getClassPattern());
        assertEquals("update", config.getMethodPattern());
        assertEquals("java.lang.String", config.getArgsTypePatterns().get(0));

        AuditItem item = snapshot.items().values().iterator().next();
        assertEquals(Integer.valueOf(5), Integer.valueOf(item.getPriority()));
        assertEquals("用户中心", item.getModule());
        assertNotNull(item.getTitleSpel());
    }

    @Test
    void overloadedMethodsKeepSeparateRules() throws Exception {
        OverloadedService bean = new OverloadedService();
        AuditSnapshot snapshot = new AnnotationAuditConfigSource(bean).load();
        assertEquals(2, snapshot.defaultRules().size());

        io.github.chad2li.audit.core.match.RuleMatcher matcher =
                new io.github.chad2li.audit.core.match.RuleMatcher();
        io.github.chad2li.audit.core.model.MethodInfo byId = io.github.chad2li.audit.core.model.MethodInfo.of(
                OverloadedService.class, OverloadedService.class.getMethod("update", Long.class));
        io.github.chad2li.audit.core.model.MethodInfo byName = io.github.chad2li.audit.core.model.MethodInfo.of(
                OverloadedService.class, OverloadedService.class.getMethod("update", String.class));

        assertEquals(1, matcher.candidates(snapshot, "", byId).size());
        assertEquals("BY_ID", matcher.candidates(snapshot, "", byId).get(0).item().getItemCode());
        assertEquals(1, matcher.candidates(snapshot, "", byName).size());
        assertEquals("BY_NAME", matcher.candidates(snapshot, "", byName).get(0).item().getItemCode());
    }
}
