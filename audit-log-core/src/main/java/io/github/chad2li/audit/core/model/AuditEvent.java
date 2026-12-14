package io.github.chad2li.audit.core.model;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 一条审计事件，也是落库单元。 */
public class AuditEvent {
    public enum Status { SUCCESS, FAILED, ROLLED_BACK }

    public static final String TARGET_TYPE_METHOD = "METHOD";
    public static final String TARGET_TYPE_DB = "DB";

    private String eventId = UUID.randomUUID().toString();
    private String tenantId = "";
    private Long itemId;
    private Long ruleId;
    private String itemCode;
    private String ruleCode;
    private String module;
    private String targetType = TARGET_TYPE_METHOD;
    private String title;
    private String content;
    private Map<String, Object> contentJson = new HashMap<String, Object>();
    private int contentSchemaVersion = 1;
    private Status status = Status.SUCCESS;
    private String errorType;
    private String errorMsg;
    private String operatorId;
    private String operatorName;
    private String traceId;
    private String requestId;
    private String ip;
    private Map<String, Object> targetKeyJson = new LinkedHashMap<String, Object>();
    private Integer costMs;
    private Long ruleRevision;
    private Long itemRevision;
    private long createdAt = System.currentTimeMillis();

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public Long getItemId() { return itemId; }
    public void setItemId(Long itemId) { this.itemId = itemId; }
    public Long getRuleId() { return ruleId; }
    public void setRuleId(Long ruleId) { this.ruleId = ruleId; }
    public String getItemCode() { return itemCode; }
    public void setItemCode(String itemCode) { this.itemCode = itemCode; }
    public String getRuleCode() { return ruleCode; }
    public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
    public String getModule() { return module; }
    public void setModule(String module) { this.module = module; }
    public String getTargetType() { return targetType; }
    public void setTargetType(String targetType) {
        this.targetType = targetType == null || targetType.trim().isEmpty() ? TARGET_TYPE_METHOD : targetType;
    }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public Map<String, Object> getContentJson() { return contentJson; }
    public void setContentJson(Map<String, Object> contentJson) { this.contentJson = contentJson == null ? new HashMap<String, Object>() : contentJson; }
    public int getContentSchemaVersion() { return contentSchemaVersion; }
    public void setContentSchemaVersion(int contentSchemaVersion) { this.contentSchemaVersion = contentSchemaVersion; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getErrorType() { return errorType; }
    public void setErrorType(String errorType) { this.errorType = errorType; }
    public String getErrorMsg() { return errorMsg; }
    public void setErrorMsg(String errorMsg) { this.errorMsg = errorMsg; }
    public String getOperatorId() { return operatorId; }
    public void setOperatorId(String operatorId) { this.operatorId = operatorId; }
    public String getOperatorName() { return operatorName; }
    public void setOperatorName(String operatorName) { this.operatorName = operatorName; }
    public String getTraceId() { return traceId; }
    public void setTraceId(String traceId) { this.traceId = traceId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public Map<String, Object> getTargetKeyJson() { return targetKeyJson; }
    public void setTargetKeyJson(Map<String, Object> targetKeyJson) {
        this.targetKeyJson = targetKeyJson == null ? new LinkedHashMap<String, Object>() : targetKeyJson;
    }
    public Integer getCostMs() { return costMs; }
    public void setCostMs(Integer costMs) { this.costMs = costMs; }
    public Long getRuleRevision() { return ruleRevision; }
    public void setRuleRevision(Long ruleRevision) { this.ruleRevision = ruleRevision; }
    public Long getItemRevision() { return itemRevision; }
    public void setItemRevision(Long itemRevision) { this.itemRevision = itemRevision; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
}
