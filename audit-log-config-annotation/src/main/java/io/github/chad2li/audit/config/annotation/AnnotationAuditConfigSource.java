package io.github.chad2li.audit.config.annotation;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.snapshot.ContentHash;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AnnotationAuditConfigSource implements AuditConfigSource {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final List<Object> beans = new java.util.concurrent.CopyOnWriteArrayList<Object>();

    public AnnotationAuditConfigSource(Collection<?> beans) {
        if (beans != null) {
            this.beans.addAll(beans);
        }
    }

    public AnnotationAuditConfigSource(Object... beans) {
        if (beans != null) {
            this.beans.addAll(Arrays.asList(beans));
        }
    }

    public void register(Object bean) {
        if (bean == null) {
            return;
        }
        for (Object existing : beans) {
            if (existing == bean) {
                return;
            }
        }
        beans.add(bean);
    }

    @Override public String name() { return "annotation"; }
    @Override public int order() { return 0; }
    @Override public boolean refreshable() { return true; }

    @Override
    public void refresh() {
        // annotations do not change at runtime; load() always rebuilds from the beans
    }

    @Override
    public AuditSnapshot load() {
        Map<String, AuditItem> itemsByCode = new LinkedHashMap<String, AuditItem>();
        List<AuditRule> rules = new ArrayList<AuditRule>();
        for (Object bean : beans) {
            if (bean == null) {
                continue;
            }
            Class<?> type = ClassUtils.getUserClass(bean);
            for (Method method : type.getDeclaredMethods()) {
                if (method.isSynthetic() || method.isBridge() || Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                AuditLog annotation = method.getAnnotation(AuditLog.class);
                if (annotation == null || isBlank(annotation.itemCode())) {
                    continue;
                }
                AuditItem item = itemsByCode.get(annotation.itemCode());
                if (item == null) {
                    item = new AuditItem();
                    item.setId(stableId("item:" + annotation.itemCode()));
                    item.setItemCode(annotation.itemCode());
                    item.setModule(annotation.module());
                    item.setTitleSpel(emptyToNull(annotation.title()));
                    item.setContentSpel(emptyToNull(annotation.content()));
                    item.setPriority(annotation.itemPriority());
                    item.setEnabled(true);
                    itemsByCode.put(annotation.itemCode(), item);
                }
                List<String> argTypes = new ArrayList<String>();
                for (Class<?> parameterType : method.getParameterTypes()) {
                    argTypes.add(parameterType.getName());
                }
                String ruleCode = type.getName() + "#" + method.getName() + "(" + join(argTypes) + ")";
                AuditRule rule = new AuditRule();
                rule.setId(stableId("rule:" + ruleCode));
                rule.setRuleCode(ruleCode);
                rule.setItemId(item.getId());
                rule.setPriority(annotation.priority());
                rule.setTargetType(AuditRule.TargetType.METHOD);
                rule.setConditionJson(conditionJson(type, method, argTypes, annotation.condition()));
                rule.setCollectJson(annotation.collect());
                rule.setEnabled(true);
                rules.add(rule);
            }
        }
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        for (AuditItem item : itemsByCode.values()) {
            item.setRevision(ContentHash.revision(canonical(item)));
            items.put(item.getId(), item);
        }
        for (AuditRule rule : rules) {
            rule.setRevision(ContentHash.revision(canonical(rule)));
        }
        long revision = ContentHash.revision(canonicalSnapshot(items, rules));
        return new DefaultAuditSnapshot(revision, rules,
                Collections.<String, List<AuditRule>>emptyMap(), items);
    }

    private String conditionJson(Class<?> type, Method method, List<String> argTypes, String condition) {
        Map<String, Object> json = new LinkedHashMap<String, Object>();
        json.put("classPattern", type.getName());
        json.put("methodPattern", method.getName());
        json.put("annotationPattern", AuditLog.class.getName());
        json.put("argsTypePatterns", argTypes);
        if (!isBlank(condition)) {
            json.put("condition", condition);
        }
        try {
            return JSON.writeValueAsString(json);
        } catch (Exception e) {
            throw new IllegalStateException("serialize annotation rule failed: " + type.getName()
                    + "#" + method.getName(), e);
        }
    }

    private String canonical(AuditItem item) {
        StringBuilder sb = new StringBuilder();
        append(sb, item.getId());
        append(sb, item.getItemCode());
        append(sb, item.getModule());
        append(sb, item.getTitleSpel());
        append(sb, item.getContentSpel());
        append(sb, item.getPriority());
        append(sb, item.isEnabled());
        return sb.toString();
    }

    private String canonical(AuditRule rule) {
        StringBuilder sb = new StringBuilder();
        append(sb, rule.getId());
        append(sb, rule.getRuleCode());
        append(sb, rule.getItemId());
        append(sb, rule.getPriority());
        append(sb, rule.getTargetType());
        append(sb, rule.getConditionJson());
        append(sb, rule.getCollectJson());
        append(sb, rule.isEnabled());
        return sb.toString();
    }

    private String canonicalSnapshot(Map<Long, AuditItem> items, List<AuditRule> rules) {
        List<String> parts = new ArrayList<String>();
        for (AuditItem item : items.values()) {
            parts.add("item\u0002" + canonical(item));
        }
        for (AuditRule rule : rules) {
            parts.add("rule\u0002" + canonical(rule));
        }
        Collections.sort(parts);
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            append(sb, part);
        }
        return sb.toString();
    }

    private void append(StringBuilder sb, Object value) {
        sb.append('\u0001');
        if (value != null) {
            sb.append(value);
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private String emptyToNull(String value) {
        return isBlank(value) ? null : value;
    }

    private String join(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String value : values) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(value);
        }
        return sb.toString();
    }

    private long stableId(String text) {
        long hash = 1125899906842597L;
        for (int i = 0; i < text.length(); i++) {
            hash = 31 * hash + text.charAt(i);
        }
        return hash & Long.MAX_VALUE;
    }
}
