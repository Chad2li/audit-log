package io.github.chad2li.audit.core.model;

/** 审计规则：METHOD（代码拦截）或 DB（表拦截），内容由 conditionJson/collectJson 承载。 */
public class AuditRule {
    public enum TargetType { METHOD, DB }

    private Long id;
    private String tenantId = "";
    private String ruleCode;
    private Long itemId;
    private int priority = 100;
    private TargetType targetType = TargetType.METHOD;
    private String conditionJson = "{}";
    private String collectJson = "{}";
    private boolean enabled = true;
    private long revision;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId == null ? "" : tenantId; }
    public String getRuleCode() { return ruleCode; }
    public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
    public TargetType getTargetType() { return targetType; }
    public void setTargetType(TargetType targetType) { this.targetType = targetType; }
    public String getConditionJson() { return conditionJson; }
    public void setConditionJson(String conditionJson) { this.conditionJson = conditionJson; }
    public String getCollectJson() { return collectJson; }
    public void setCollectJson(String collectJson) { this.collectJson = collectJson; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public long getRevision() { return revision; }
    public void setRevision(long revision) { this.revision = revision; }
}
