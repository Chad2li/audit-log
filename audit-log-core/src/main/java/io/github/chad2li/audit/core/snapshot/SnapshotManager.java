package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;

public class SnapshotManager {
    private static final int DEFAULT_TENANT_VIEW_LIMIT = 1024;
    private static final char FIELD_SEPARATOR = '\u0001';
    private static final String NULL_FIELD = "\u0000";

    private final List<AuditConfigSource> sources;
    private final int tenantViewLimit;
    private final AtomicReference<CompiledSnapshot> current =
            new AtomicReference<CompiledSnapshot>(CompiledSnapshot.empty());

    public SnapshotManager(List<AuditConfigSource> sources) {
        this(sources, DEFAULT_TENANT_VIEW_LIMIT);
    }

    public SnapshotManager(List<AuditConfigSource> sources, int tenantViewLimit) {
        this.sources = new ArrayList<AuditConfigSource>(
                sources == null ? Collections.<AuditConfigSource>emptyList() : sources);
        Collections.sort(this.sources, new Comparator<AuditConfigSource>() {
            @Override public int compare(AuditConfigSource a, AuditConfigSource b) {
                return Integer.compare(a.order(), b.order());
            }
        });
        this.tenantViewLimit = Math.max(0, tenantViewLimit);
        refresh();
    }

    public CompiledSnapshot current() {
        return current.get();
    }

    public void refresh() {
        Merged merged = merge();
        validate(merged.snapshot);
        String contentHash = ContentHash.sha256(merged.content);
        CompiledSnapshot existing = current.get();
        if (existing != null && contentHash.equals(existing.contentHash())) {
            // 内容未变：复用旧快照，候选缓存与租户视图不失效。
            return;
        }
        current.set(new CompiledSnapshot(merged.snapshot, contentHash, tenantViewLimit));
    }

    private Merged merge() {
        List<AuditRule> defaultRules = new ArrayList<AuditRule>();
        Map<String, List<AuditRule>> tenantRules = new LinkedHashMap<String, List<AuditRule>>();
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        Map<String, AuditRule> seenDefault = new HashMap<String, AuditRule>();
        Map<String, Map<String, AuditRule>> seenTenant = new HashMap<String, Map<String, AuditRule>>();
        for (AuditConfigSource source : sources) {
            AuditSnapshot snapshot;
            try {
                snapshot = source.load();
            } catch (RuntimeException e) {
                throw new AuditConfigException("load config source failed: " + source.name(), e);
            }
            if (snapshot == null) {
                continue;
            }
            for (AuditRule rule : snapshot.defaultRules()) {
                if (rule.getRuleCode() == null) {
                    defaultRules.add(rule);
                } else if (!seenDefault.containsKey(rule.getRuleCode())) {
                    seenDefault.put(rule.getRuleCode(), rule);
                    defaultRules.add(rule);
                }
            }
            for (Map.Entry<String, List<AuditRule>> entry : snapshot.tenantRules().entrySet()) {
                String tenant = entry.getKey() == null ? "" : entry.getKey();
                List<AuditRule> target = tenantRules.get(tenant);
                if (target == null) {
                    target = new ArrayList<AuditRule>();
                    tenantRules.put(tenant, target);
                }
                Map<String, AuditRule> seen = seenTenant.get(tenant);
                if (seen == null) {
                    seen = new HashMap<String, AuditRule>();
                    seenTenant.put(tenant, seen);
                }
                for (AuditRule rule : entry.getValue()) {
                    if (rule.getRuleCode() == null) {
                        target.add(rule);
                    } else if (!seen.containsKey(rule.getRuleCode())) {
                        seen.put(rule.getRuleCode(), rule);
                        target.add(rule);
                    }
                }
            }
            for (AuditItem item : snapshot.items().values()) {
                if (item.getId() == null) {
                    continue;
                }
                if (!items.containsKey(item.getId())) {
                    items.put(item.getId(), item);
                }
            }
        }
        AuditSnapshot merged = new DefaultAuditSnapshot(0L, defaultRules, tenantRules, items);
        return new Merged(merged, canonicalContent(defaultRules, tenantRules, items));
    }

    /**
     * 合并后全部行为内容的稳定表示；字段顺序固定、规则与条目排序固定，
     * 保证同一内容得到同一 hash。
     */
    private String canonicalContent(List<AuditRule> defaultRules,
                                    Map<String, List<AuditRule>> tenantRules,
                                    Map<Long, AuditItem> items) {
        StringBuilder sb = new StringBuilder();
        for (AuditItem item : new TreeMap<Long, AuditItem>(items).values()) {
            sb.append("item");
            field(sb, item.getId());
            field(sb, item.getTenantId());
            field(sb, item.getItemCode());
            field(sb, item.getModule());
            field(sb, item.getTitleSpel());
            field(sb, item.getContentSpel());
            field(sb, item.getRemark());
            field(sb, item.getPriority());
            field(sb, item.isEnabled());
            sb.append('\n');
        }
        appendRules(sb, "", defaultRules);
        for (Map.Entry<String, List<AuditRule>> entry : new TreeMap<String, List<AuditRule>>(tenantRules).entrySet()) {
            appendRules(sb, entry.getKey(), entry.getValue());
        }
        return sb.toString();
    }

    private void appendRules(StringBuilder sb, String tenant, List<AuditRule> rules) {
        List<AuditRule> sorted = new ArrayList<AuditRule>(rules);
        Collections.sort(sorted, new Comparator<AuditRule>() {
            @Override public int compare(AuditRule a, AuditRule b) {
                int code = nullSafe(a.getRuleCode()).compareTo(nullSafe(b.getRuleCode()));
                if (code != 0) {
                    return code;
                }
                return Long.compare(a.getId() == null ? 0L : a.getId(), b.getId() == null ? 0L : b.getId());
            }
        });
        for (AuditRule rule : sorted) {
            sb.append("rule");
            field(sb, tenant);
            field(sb, rule.getId());
            field(sb, rule.getRuleCode());
            field(sb, rule.getItemId());
            field(sb, rule.getPriority());
            field(sb, rule.getTargetType() == null ? null : rule.getTargetType().name());
            field(sb, rule.getClassPattern());
            field(sb, rule.getMethodPattern());
            field(sb, rule.getAnnotationPattern());
            field(sb, rule.getArgsTypePatterns());
            field(sb, rule.getReturnTypePattern());
            field(sb, rule.getExcludePattern());
            field(sb, rule.getConditionSpelBefore());
            field(sb, rule.getConditionSpelAfter());
            field(sb, rule.getCollectJson());
            field(sb, rule.isEnabled());
            sb.append('\n');
        }
    }

    private void field(StringBuilder sb, Object value) {
        sb.append(value == null ? NULL_FIELD : String.valueOf(value)).append(FIELD_SEPARATOR);
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private void validate(AuditSnapshot snapshot) {
        validateRules(snapshot.defaultRules(), snapshot.items());
        for (List<AuditRule> rules : snapshot.tenantRules().values()) {
            validateRules(rules, snapshot.items());
        }
    }

    private void validateRules(List<AuditRule> rules, Map<Long, AuditItem> items) {
        for (AuditRule rule : rules) {
            if (!rule.isEnabled()) {
                continue;
            }
            if (rule.getItemId() == null || !items.containsKey(rule.getItemId())) {
                throw new AuditConfigException("rule " + rule.getRuleCode() + " references missing item " + rule.getItemId());
            }
        }
    }

    private static final class Merged {
        private final AuditSnapshot snapshot;
        private final String content;

        private Merged(AuditSnapshot snapshot, String content) {
            this.snapshot = snapshot;
            this.content = content;
        }
    }
}
