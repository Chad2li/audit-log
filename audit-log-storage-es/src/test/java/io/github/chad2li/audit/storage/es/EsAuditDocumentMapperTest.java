package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.model.AuditEvent;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EsAuditDocumentMapperTest {
    private static AuditEvent fullEvent() {
        AuditEvent e = new AuditEvent();
        e.setEventId("e1");
        e.setTenantId("t1");
        e.setItemId(1L);
        e.setRuleId(2L);
        e.setItemCode("LOGIN");
        e.setRuleCode("R1");
        e.setModule("M");
        e.setTitle("登录");
        e.setContent("张三登录");
        Map<String, Object> json = new HashMap<String, Object>();
        json.put("name", "张三");
        e.setContentJson(json);
        e.setContentSchemaVersion(2);
        e.setStatus(AuditEvent.Status.FAILED);
        e.setErrorType("E");
        e.setErrorMsg("msg");
        e.setOperatorId("u1");
        e.setOperatorName("测试员");
        e.setTraceId("tr1");
        e.setRequestId("rq1");
        e.setIp("127.0.0.1");
        e.setTargetType(AuditEvent.TARGET_TYPE_DB);
        e.getTargetKeyJson().put("id", 42L);
        e.getTargetKeyJson().put("user_code", "U001");
        e.setCostMs(12);
        e.setRuleRevision(3L);
        e.setItemRevision(4L);
        e.setCreatedAt(123L);
        return e;
    }

    @Test
    void mapsAllFields() {
        EsAuditDocument doc = EsAuditDocumentMapper.toDocument(fullEvent());

        assertEquals("e1", doc.getId());
        Map<String, Object> s = doc.getSource();
        assertEquals("e1", s.get("eventId"));
        assertEquals("t1", s.get("tenantId"));
        assertEquals(1L, s.get("itemId"));
        assertEquals(2L, s.get("ruleId"));
        assertEquals("LOGIN", s.get("itemCode"));
        assertEquals("R1", s.get("ruleCode"));
        assertEquals("M", s.get("module"));
        assertEquals("登录", s.get("title"));
        assertEquals("张三登录", s.get("content"));
        assertEquals("张三", ((Map<?, ?>) s.get("contentJson")).get("name"));
        assertEquals(2, s.get("contentSchemaVersion"));
        assertEquals("FAILED", s.get("status"));
        assertEquals("E", s.get("errorType"));
        assertEquals("msg", s.get("errorMsg"));
        assertEquals("u1", s.get("operatorId"));
        assertEquals("测试员", s.get("operatorName"));
        assertEquals("tr1", s.get("traceId"));
        assertEquals("rq1", s.get("requestId"));
        assertEquals("127.0.0.1", s.get("ip"));
        assertEquals("DB", s.get("targetType"));
        assertEquals(42L, ((Map<?, ?>) s.get("targetKeyJson")).get("id"));
        assertEquals("U001", ((Map<?, ?>) s.get("targetKeyJson")).get("user_code"));
        assertFalse(s.containsKey("targetKey"));
        assertEquals(12, s.get("costMs"));
        assertEquals(3L, s.get("ruleRevision"));
        assertEquals(4L, s.get("itemRevision"));
        assertEquals(Long.valueOf(123L), s.get("createdAt"));
    }

    @Test
    void omitsNullFields() {
        AuditEvent e = new AuditEvent();
        e.setEventId("e1");
        e.setCreatedAt(123L);

        Map<String, Object> s = EsAuditDocumentMapper.toDocument(e).getSource();

        assertFalse(s.containsKey("itemId"));
        assertFalse(s.containsKey("ruleId"));
        assertFalse(s.containsKey("title"));
        assertFalse(s.containsKey("content"));
        assertFalse(s.containsKey("errorType"));
        assertFalse(s.containsKey("costMs"));
        assertTrue(((Map<?, ?>) s.get("contentJson")).isEmpty());
        assertEquals("METHOD", s.get("targetType"));
        assertTrue(((Map<?, ?>) s.get("targetKeyJson")).isEmpty());
    }

    @Test
    void toDocumentsPreservesIds() {
        AuditEvent a = new AuditEvent();
        a.setEventId("e1");
        AuditEvent b = new AuditEvent();
        b.setEventId("e2");

        List<EsAuditDocument> docs = EsAuditDocumentMapper.toDocuments(java.util.Arrays.asList(a, b));

        assertEquals(2, docs.size());
        assertEquals("e1", docs.get(0).getId());
        assertEquals("e2", docs.get(1).getId());
    }

    @Test
    void usesLinkedHashMapOrder() {
        assertInstanceOf(LinkedHashMap.class, EsAuditDocumentMapper.toDocument(fullEvent()).getSource());
    }
}
