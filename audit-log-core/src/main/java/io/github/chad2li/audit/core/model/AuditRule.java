package io.github.chad2li.audit.core.model;

import java.util.ArrayList;
import java.util.List;

public class AuditRule {
    public enum TargetType { METHOD, MYBATIS, CUSTOM }

    private Long id;
    private String tenantId = "";
    private String ruleCode;
    private Long itemId;
    private int priority = 100;
    private TargetType targetType = TargetType.METHOD;
    private String classPattern;
    private String methodPattern;
    private String annotationPattern;
    private List<String> argsTypePatterns = new ArrayList<String>();
    private String returnTypePattern;
    private String excludePattern;
    private String conditionSpelBefore;
    private String conditionSpelAfter;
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
    public void setTargetType(TargetType targetType) { this.targetType = targetType == null ? TargetType.METHOD : targetType; }
    public String getClassPattern() { return classPattern; }
    public void setClassPattern(String classPattern) { this.classPattern = classPattern; }
    public String getMethodPattern() { return methodPattern; }
    public void setMethodPattern(String methodPattern) { this.methodPattern = methodPattern; }
    public String getAnnotationPattern() { return annotationPattern; }
    public void setAnnotationPattern(String annotationPattern) { this.annotationPattern = annotationPattern; }
    public List<String> getArgsTypePatterns() { return argsTypePatterns; }
    public void setArgsTypePatterns(List<String> argsTypePatterns) { this.argsTypePatterns = argsTypePatterns == null ? new ArrayList<String>() : argsTypePatterns; }
    public String getReturnTypePattern() { return returnTypePattern; }
    public void setReturnTypePattern(String returnTypePattern) { this.returnTypePattern = returnTypePattern; }
    public String getExcludePattern() { return excludePattern; }
    public void setExcludePattern(String excludePattern) { this.excludePattern = excludePattern; }
    public String getConditionSpelBefore() { return conditionSpelBefore; }
    public void setConditionSpelBefore(String conditionSpelBefore) { this.conditionSpelBefore = conditionSpelBefore; }
    public String getConditionSpelAfter() { return conditionSpelAfter; }
    public void setConditionSpelAfter(String conditionSpelAfter) { this.conditionSpelAfter = conditionSpelAfter; }
    public String getCollectJson() { return collectJson; }
    public void setCollectJson(String collectJson) { this.collectJson = collectJson == null ? "{}" : collectJson; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public long getRevision() { return revision; }
    public void setRevision(long revision) { this.revision = revision; }
}
