package io.github.chad2li.audit.core.match;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;

public class SelectedRule {
    private final AuditItem item;
    private final AuditRule rule;

    public SelectedRule(AuditItem item, AuditRule rule) {
        this.item = item;
        this.rule = rule;
    }
    public AuditItem item() { return item; }
    public AuditRule rule() { return rule; }
}
