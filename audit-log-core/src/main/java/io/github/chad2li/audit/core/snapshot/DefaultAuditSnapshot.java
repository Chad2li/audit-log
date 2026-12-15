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
        return SnapshotCompiler.forTenant(this, tenantId);
    }
}
