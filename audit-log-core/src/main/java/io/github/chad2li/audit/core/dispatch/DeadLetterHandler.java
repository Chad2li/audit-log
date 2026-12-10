package io.github.chad2li.audit.core.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditFailureHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.Map;

public class DeadLetterHandler implements AuditFailureHandler {
    private static final Logger log = LoggerFactory.getLogger(DeadLetterHandler.class);
    private final File file;
    private final ObjectMapper mapper = new ObjectMapper();

    public DeadLetterHandler(File file) {
        this.file = file;
    }

    @Override
    public synchronized void handle(AuditEvent event, Throwable error) {
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put("eventId", event.getEventId());
        payload.put("tenantId", event.getTenantId());
        payload.put("itemCode", event.getItemCode());
        payload.put("ruleCode", event.getRuleCode());
        payload.put("status", event.getStatus());
        payload.put("content", event.getContent());
        payload.put("contentJson", event.getContentJson());
        payload.put("error", error == null ? null : error.toString());
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            Writer writer = new FileWriter(file, true);
            try {
                writer.write(mapper.writeValueAsString(payload));
                writer.write(System.lineSeparator());
            } finally {
                writer.close();
            }
        } catch (IOException e) {
            log.error("write dead letter failed, event={}", event.getEventId(), e);
        }
    }
}
