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
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

public class SnapshotManager {
    private final List<AuditConfigSource> sources;
    private final AtomicReference<AuditSnapshot> current = new AtomicReference<AuditSnapshot>(
            new DefaultAuditSnapshot(0L, Collections.<AuditRule>emptyList(),
                    Collections.<String, List<AuditRule>>emptyMap(), Collections.<Long, AuditItem>emptyMap()));

    public SnapshotManager(List<AuditConfigSource> sources) {
        this.sources = new ArrayList<AuditConfigSource>(sources == null ? Collections.<AuditConfigSource>emptyList() : sources);
        Collections.sort(this.sources, new Comparator<AuditConfigSource>() {
            @Override public int compare(AuditConfigSource a, AuditConfigSource b) {
                return Integer.compare(a.order(), b.order());
            }
        });
        refresh();
    }

    public AuditSnapshot current() {
        return current.get();
    }

    public void refresh() {
        AuditSnapshot merged = merge();
        validate(merged);
        current.set(merged);
    }

    private AuditSnapshot merge() {
        List<AuditRule> defaultRules = new ArrayList<AuditRule>();
        Map<String, List<AuditRule>> tenantRules = new LinkedHashMap<String, List<AuditRule>>();
        Map<Long, AuditItem> items = new LinkedHashMap<Long, AuditItem>();
        Map<String, AuditRule> seenDefault = new HashMap<String, AuditRule>();
        Map<String, Map<String, AuditRule>> seenTenant = new HashMap<String, Map<String, AuditRule>>();
        long revision = 0L;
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
            revision = Math.max(revision, snapshot.revision());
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
        return new DefaultAuditSnapshot(revision, defaultRules, tenantRules, items);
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
            compile(rule.getClassPattern());
            compile(rule.getMethodPattern());
            compile(rule.getAnnotationPattern());
            compile(rule.getExcludePattern());
            compile(rule.getReturnTypePattern());
            if (rule.getArgsTypePatterns() != null) {
                for (String pattern : rule.getArgsTypePatterns()) {
                    compile(pattern);
                }
            }
        }
    }

    private void compile(String glob) {
        if (glob != null && !glob.trim().isEmpty()) {
            Pattern.compile(io.github.chad2li.audit.core.match.RuleMatcher.toRegex(glob));
        }
    }
}
