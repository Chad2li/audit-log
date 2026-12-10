package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DefaultAuditSnapshot implements AuditSnapshot {
    private final long revision;
    private final List<AuditRule> defaultRules;
    private final Map<String, List<AuditRule>> tenantRules;
    private final Map<Long, AuditItem> items;

    public DefaultAuditSnapshot(long revision, List<AuditRule> defaultRules,
                                Map<String, List<AuditRule>> tenantRules,
                                Map<Long, AuditItem> items) {
        this.revision = revision;
        this.defaultRules = defaultRules == null ? Collections.<AuditRule>emptyList() : new ArrayList<AuditRule>(defaultRules);
        this.tenantRules = tenantRules == null ? Collections.<String, List<AuditRule>>emptyMap() : tenantRules;
        this.items = items == null ? Collections.<Long, AuditItem>emptyMap() : items;
    }

    @Override public long revision() { return revision; }
    @Override public List<AuditRule> defaultRules() { return defaultRules; }
    @Override public Map<String, List<AuditRule>> tenantRules() { return tenantRules; }
    @Override public Map<Long, AuditItem> items() { return items; }

    @Override
    public AuditSnapshot forTenant(String tenantId) {
        String tid = tenantId == null ? "" : tenantId;
        if (tid.isEmpty() && (tenantRules == null || tenantRules.isEmpty())) {
            return this;
        }
        Map<String, AuditRule> mergedRules = new LinkedHashMap<String, AuditRule>();
        for (AuditRule rule : defaultRules) {
            if (rule.getRuleCode() != null) {
                mergedRules.put(rule.getRuleCode(), rule);
            }
        }
        List<AuditRule> overrides = tenantRules.get(tid);
        if (overrides != null) {
            for (AuditRule rule : overrides) {
                if (rule.getRuleCode() != null) {
                    mergedRules.put(rule.getRuleCode(), rule);
                }
            }
        }

        Map<String, AuditItem> byCode = new LinkedHashMap<String, AuditItem>();
        Map<String, AuditItem> defaultByCode = new LinkedHashMap<String, AuditItem>();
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
        Map<Long, AuditItem> tenantItems = new LinkedHashMap<Long, AuditItem>();
        for (AuditItem item : byCode.values()) {
            if (item.getId() != null) {
                tenantItems.put(item.getId(), item);
            }
        }
        for (Map.Entry<String, AuditItem> entry : defaultByCode.entrySet()) {
            AuditItem tenantItem = byCode.get(entry.getKey());
            if (tenantItem != entry.getValue() && entry.getValue().getId() != null) {
                tenantItems.put(entry.getValue().getId(), tenantItem);
            }
        }
        return new DefaultAuditSnapshot(revision, new ArrayList<AuditRule>(mergedRules.values()),
                Collections.<String, List<AuditRule>>emptyMap(), tenantItems);
    }
}
