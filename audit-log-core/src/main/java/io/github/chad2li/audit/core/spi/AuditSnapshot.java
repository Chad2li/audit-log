package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;

import java.util.List;
import java.util.Map;

public interface AuditSnapshot {
    long revision();
    List<AuditRule> defaultRules();
    Map<String, List<AuditRule>> tenantRules();
    Map<Long, AuditItem> items();
    AuditSnapshot forTenant(String tenantId);
}
