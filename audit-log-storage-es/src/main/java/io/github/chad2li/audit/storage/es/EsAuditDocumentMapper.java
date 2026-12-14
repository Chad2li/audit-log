package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.model.AuditEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 把 {@link AuditEvent} 映射为 camelCase 字段的 ES 文档。 */
public final class EsAuditDocumentMapper {
    private EsAuditDocumentMapper() {
    }

    public static EsAuditDocument toDocument(AuditEvent event) {
        Map<String, Object> source = new LinkedHashMap<String, Object>();
        put(source, "eventId", event.getEventId());
        put(source, "tenantId", event.getTenantId());
        put(source, "itemId", event.getItemId());
        put(source, "ruleId", event.getRuleId());
        put(source, "itemCode", event.getItemCode());
        put(source, "ruleCode", event.getRuleCode());
        put(source, "module", event.getModule());
        source.put("targetType", event.getTargetType() == null ? AuditEvent.TARGET_TYPE_METHOD : event.getTargetType());
        put(source, "title", event.getTitle());
        put(source, "content", event.getContent());
        Map<String, Object> contentJson = event.getContentJson();
        source.put("contentJson", contentJson == null
                ? new LinkedHashMap<String, Object>() : contentJson);
        put(source, "contentSchemaVersion", event.getContentSchemaVersion());
        put(source, "status", event.getStatus() == null ? null : event.getStatus().name());
        put(source, "errorType", event.getErrorType());
        put(source, "errorMsg", event.getErrorMsg());
        put(source, "operatorId", event.getOperatorId());
        put(source, "operatorName", event.getOperatorName());
        put(source, "traceId", event.getTraceId());
        put(source, "requestId", event.getRequestId());
        put(source, "ip", event.getIp());
        Map<String, Object> targetKeyJson = event.getTargetKeyJson();
        source.put("targetKeyJson", targetKeyJson == null
                ? new LinkedHashMap<String, Object>() : targetKeyJson);
        put(source, "costMs", event.getCostMs());
        put(source, "ruleRevision", event.getRuleRevision());
        put(source, "itemRevision", event.getItemRevision());
        put(source, "createdAt", Long.valueOf(event.getCreatedAt()));
        return new EsAuditDocument(event.getEventId(), source);
    }

    public static List<EsAuditDocument> toDocuments(List<AuditEvent> events) {
        List<EsAuditDocument> documents = new ArrayList<EsAuditDocument>(events.size());
        for (AuditEvent event : events) {
            documents.add(toDocument(event));
        }
        return documents;
    }

    private static void put(Map<String, Object> source, String field, Object value) {
        if (value != null) {
            source.put(field, value);
        }
    }
}
