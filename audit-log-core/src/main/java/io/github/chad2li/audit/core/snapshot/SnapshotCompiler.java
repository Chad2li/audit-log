package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 快照构建管线：合并配置源 → 稳定 ID/规范化哈希 → 生成合并快照。
 *
 * <p>所有配置源与 {@link SnapshotManager} 共用本类，避免各模块各自实现重复的
 * canonical 序列化、稳定 ID 与租户合并逻辑。</p>
 */
public final class SnapshotCompiler {
    private static final char FIELD_SEPARATOR = '\u0001';
    private static final String NULL_FIELD = "\u0000";

    private SnapshotCompiler() {
    }

    /** 稳定的 64 位正数 ID，用于无数据库主键的配置（注解 / properties）。 */
    public static long stableId(String text) {
        long hash = 1125899906842597L;
        if (text != null) {
            for (int i = 0; i < text.length(); i++) {
                hash = 31 * hash + text.charAt(i);
            }
        }
        return hash & Long.MAX_VALUE;
    }

    public static long revisionOfItem(AuditItem item) {
        return ContentHash.revision(canonicalItem(item));
    }

    public static long revisionOfRule(AuditRule rule) {
        return ContentHash.revision(canonicalRule(rule));
    }

    public static long revisionOfSnapshot(Map<Long, AuditItem> items, List<AuditRule> rules) {
        return ContentHash.revision(canonicalContent(rules,
                Collections.<String, List<AuditRule>>emptyMap(), items));
    }

    public static String canonicalItem(AuditItem item) {
        StringBuilder sb = new StringBuilder();
        field(sb, item.getId());
        field(sb, item.getTenantId());
        field(sb, item.getItemCode());
        field(sb, item.getModule());
        field(sb, item.getTitleSpel());
        field(sb, item.getContentSpel());
        field(sb, item.getRemark());
        field(sb, item.getPriority());
        field(sb, item.isEnabled());
        field(sb, item.getRevision());
        return sb.toString();
    }

    public static String canonicalRule(AuditRule rule) {
        StringBuilder sb = new StringBuilder();
        field(sb, rule.getId());
        field(sb, rule.getTenantId());
        field(sb, rule.getRuleCode());
        field(sb, rule.getItemId());
        field(sb, rule.getPriority());
        field(sb, rule.getTargetType() == null ? null : rule.getTargetType().name());
        field(sb, rule.getConditionJson());
        field(sb, rule.getCollectJson());
        field(sb, rule.isEnabled());
        field(sb, rule.getRevision());
        return sb.toString();
    }

    /**
     * 合并后全部行为内容的稳定表示；字段顺序固定、规则与条目排序固定，
     * 保证同一内容得到同一 hash。
     */
    public static String canonicalContent(List<AuditRule> defaultRules,
                                          Map<String, List<AuditRule>> tenantRules,
                                          Map<Long, AuditItem> items) {
        StringBuilder sb = new StringBuilder();
        for (AuditItem item : new TreeMap<Long, AuditItem>(items == null
                ? Collections.<Long, AuditItem>emptyMap() : items).values()) {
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
            field(sb, item.getRevision());
            sb.append('\n');
        }
        appendRules(sb, "", defaultRules == null ? Collections.<AuditRule>emptyList() : defaultRules);
        if (tenantRules != null) {
            for (Map.Entry<String, List<AuditRule>> entry :
                    new TreeMap<String, List<AuditRule>>(tenantRules).entrySet()) {
                appendRules(sb, entry.getKey(), entry.getValue());
            }
        }
        return sb.toString();
    }

    private static void appendRules(StringBuilder sb, String tenant, List<AuditRule> rules) {
        if (rules == null) {
            return;
        }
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
            field(sb, rule.getConditionJson());
            field(sb, rule.getCollectJson());
            field(sb, rule.isEnabled());
            field(sb, rule.getRevision());
            sb.append('\n');
        }
    }

    private static void field(StringBuilder sb, Object value) {
        sb.append(value == null ? NULL_FIELD : String.valueOf(value)).append(FIELD_SEPARATOR);
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    /** 合并多个配置源：按 order 排序，重复 rule_code 先到先得，未知 ID 条目先到先得。 */
    public static MergedSnapshot merge(List<AuditConfigSource> sources) {
        List<AuditConfigSource> ordered = new ArrayList<AuditConfigSource>(
                sources == null ? Collections.<AuditConfigSource>emptyList() : sources);
        Collections.sort(ordered, new Comparator<AuditConfigSource>() {
            @Override public int compare(AuditConfigSource a, AuditConfigSource b) {
                return Integer.compare(a.order(), b.order());
            }
        });

        List<AuditRule> defaultRules = new ArrayList<AuditRule>();
        Map<String, List<AuditRule>> tenantRules = new LinkedHashMap<String, List<AuditRule>>();
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        java.util.Set<String> seenDefault = new java.util.HashSet<String>();
        Map<String, java.util.Set<String>> seenTenant = new LinkedHashMap<String, java.util.Set<String>>();
        for (AuditConfigSource source : ordered) {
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
                if (rule == null) {
                    continue;
                }
                if (rule.getRuleCode() == null) {
                    defaultRules.add(rule);
                } else if (seenDefault.add(rule.getRuleCode())) {
                    defaultRules.add(rule);
                }
            }
            if (snapshot.tenantRules() != null) {
                for (Map.Entry<String, List<AuditRule>> entry : snapshot.tenantRules().entrySet()) {
                    String tenant = entry.getKey() == null ? "" : entry.getKey();
                    List<AuditRule> target = tenantRules.get(tenant);
                    if (target == null) {
                        target = new ArrayList<AuditRule>();
                        tenantRules.put(tenant, target);
                    }
                    java.util.Set<String> seen = seenTenant.get(tenant);
                    if (seen == null) {
                        seen = new java.util.HashSet<String>();
                        seenTenant.put(tenant, seen);
                    }
                    for (AuditRule rule : entry.getValue()) {
                        if (rule == null) {
                            continue;
                        }
                        if (rule.getRuleCode() == null) {
                            target.add(rule);
                        } else if (seen.add(rule.getRuleCode())) {
                            target.add(rule);
                        }
                    }
                }
            }
            for (AuditItem item : snapshot.items().values()) {
                if (item == null || item.getId() == null) {
                    continue;
                }
                if (!items.containsKey(item.getId())) {
                    items.put(item.getId(), item);
                }
            }
        }
        AuditSnapshot merged = new DefaultAuditSnapshot(0L, defaultRules, tenantRules, items);
        String canonical = canonicalContent(defaultRules, tenantRules, items);
        return new MergedSnapshot(merged, canonical);
    }

    public static void validate(AuditSnapshot snapshot) {
        for (AuditRule rule : snapshot.defaultRules()) {
            validateRule(rule, snapshot.items());
        }
        if (snapshot.tenantRules() != null) {
            for (List<AuditRule> rules : snapshot.tenantRules().values()) {
                for (AuditRule rule : rules) {
                    validateRule(rule, snapshot.items());
                }
            }
        }
    }

    private static void validateRule(AuditRule rule, Map<Long, AuditItem> items) {
        if (rule == null || !rule.isEnabled()) {
            return;
        }
        if (rule.getItemId() == null || !items.containsKey(rule.getItemId())) {
            throw new AuditConfigException("rule " + rule.getRuleCode()
                    + " references missing item " + rule.getItemId());
        }
    }

    /**
     * 统一租户规则合并：有 ruleCode 的规则按 code 覆盖默认规则（保持默认顺序），
     * 无 ruleCode 的规则按出现顺序追加。租户视图与 primaryKey 冲突校验共用本方法。
     */
    public static List<AuditRule> tenantRules(List<AuditRule> defaultRules,
                                             Map<String, List<AuditRule>> allTenantRules,
                                             String tenantId) {
        String tid = tenantId == null ? "" : tenantId;
        Map<String, AuditRule> byCode = new LinkedHashMap<String, AuditRule>();
        List<AuditRule> uncoded = new ArrayList<AuditRule>();
        if (defaultRules != null) {
            for (AuditRule rule : defaultRules) {
                if (rule == null) {
                    continue;
                }
                if (rule.getRuleCode() == null) {
                    uncoded.add(rule);
                } else {
                    byCode.put(rule.getRuleCode(), rule);
                }
            }
        }
        List<AuditRule> overrides = allTenantRules == null ? null : allTenantRules.get(tid);
        if (overrides != null) {
            for (AuditRule rule : overrides) {
                if (rule == null) {
                    continue;
                }
                if (rule.getRuleCode() == null) {
                    uncoded.add(rule);
                } else {
                    byCode.put(rule.getRuleCode(), rule);
                }
            }
        }
        List<AuditRule> result = new ArrayList<AuditRule>(byCode.size() + uncoded.size());
        result.addAll(byCode.values());
        result.addAll(uncoded);
        return result;
    }

    /** 统一租户条目视图：租户条目按 item_code 覆盖默认条目，并保留默认 ID 别名。 */
    public static Map<Long, AuditItem> tenantItems(Map<Long, AuditItem> items, String tenantId) {
        String tid = tenantId == null ? "" : tenantId;
        Map<String, AuditItem> byCode = new LinkedHashMap<String, AuditItem>();
        Map<String, AuditItem> defaultByCode = new LinkedHashMap<String, AuditItem>();
        if (items != null) {
            for (AuditItem item : items.values()) {
                if (item.getTenantId() == null || item.getTenantId().isEmpty()) {
                    byCode.put(item.getItemCode(), item);
                    defaultByCode.put(item.getItemCode(), item);
                }
            }
            for (AuditItem item : items.values()) {
                if (tid.equals(item.getTenantId())) {
                    byCode.put(item.getItemCode(), item);
                }
            }
        }
        Map<Long, AuditItem> result = new LinkedHashMap<Long, AuditItem>();
        for (AuditItem item : byCode.values()) {
            if (item.getId() != null) {
                result.put(item.getId(), item);
            }
        }
        for (Map.Entry<String, AuditItem> entry : defaultByCode.entrySet()) {
            AuditItem tenantItem = byCode.get(entry.getKey());
            if (tenantItem != entry.getValue() && entry.getValue().getId() != null) {
                result.put(entry.getValue().getId(), tenantItem);
            }
        }
        return result;
    }

    /** 由原始（或已合并）快照构建租户视图，供 DefaultAuditSnapshot 与 CompiledSnapshot 共用。 */
    public static AuditSnapshot forTenant(AuditSnapshot snapshot, String tenantId) {
        String tid = tenantId == null ? "" : tenantId;
        if (tid.isEmpty() && (snapshot.tenantRules() == null || snapshot.tenantRules().isEmpty())) {
            return snapshot;
        }
        List<AuditRule> rules = tenantRules(snapshot.defaultRules(), snapshot.tenantRules(), tid);
        Map<Long, AuditItem> tenantItems = tenantItems(snapshot.items(), tid);
        return new DefaultAuditSnapshot(snapshot.revision(), rules,
                Collections.<String, List<AuditRule>>emptyMap(), tenantItems);
    }

    /** 合并结果：原始快照与规范化内容文本。 */
    public static final class MergedSnapshot {
        private final AuditSnapshot snapshot;
        private final String canonicalContent;

        MergedSnapshot(AuditSnapshot snapshot, String canonicalContent) {
            this.snapshot = snapshot;
            this.canonicalContent = canonicalContent;
        }

        public AuditSnapshot snapshot() {
            return snapshot;
        }

        public String canonicalContent() {
            return canonicalContent;
        }
    }
}
