package io.github.chad2li.audit.core.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditFailureHandler;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 死信文件：单行 JSON，按文件大小轮转，保留有限个备份。
 *
 * <p>写入失败仅记录 error，不向调用方抛出，避免死信处理拖垮业务线程。</p>
 */
public class DeadLetterHandler implements AuditFailureHandler {
    private static final Logger log = LoggerFactory.getLogger(DeadLetterHandler.class);
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final long DEFAULT_MAX_BYTES = 10L * 1024 * 1024;
    private static final int DEFAULT_MAX_BACKUPS = 2;

    private final File file;
    private final long maxBytes;
    private final int maxBackups;
    private final AuditMetrics metrics;
    private final ObjectMapper mapper = new ObjectMapper();

    public DeadLetterHandler(File file) {
        this(file, DEFAULT_MAX_BYTES, DEFAULT_MAX_BACKUPS, null);
    }

    public DeadLetterHandler(File file, long maxBytes, int maxBackups) {
        this(file, maxBytes, maxBackups, null);
    }

    public DeadLetterHandler(File file, long maxBytes, int maxBackups, AuditMetrics metrics) {
        this.file = file;
        this.maxBytes = maxBytes > 0 ? maxBytes : DEFAULT_MAX_BYTES;
        this.maxBackups = Math.max(0, maxBackups);
        this.metrics = metrics;
    }

    @Override
    public synchronized void handle(AuditEvent event, Throwable error) {
        byte[] line = serialize(event, error);
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
                throw new IOException("cannot create dead letter directory: " + parent);
            }
            rotateIfNeeded(line.length);
            OutputStream out = new FileOutputStream(file, true);
            try {
                out.write(line);
            } finally {
                out.close();
            }
            incrementCount();
        } catch (IOException e) {
            log.error("write dead letter failed, event={}", event.getEventId(), e);
        }
    }

    private byte[] serialize(AuditEvent event, Throwable error) {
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
            return (mapper.writeValueAsString(payload) + System.lineSeparator()).getBytes(UTF_8);
        } catch (Exception e) {
            // 序列化失败时仍落一条可读死信，不丢事件标识。
            String fallback = "{\"eventId\":\"" + safe(event.getEventId())
                    + "\",\"serializeError\":\"" + safe(e.getClass().getName()) + "\"}"
                    + System.lineSeparator();
            return fallback.getBytes(UTF_8);
        }
    }

    private String safe(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private void rotateIfNeeded(int incomingBytes) {
        if (!file.exists() || file.length() == 0) {
            return;
        }
        if (file.length() + incomingBytes <= maxBytes) {
            return;
        }
        if (maxBackups == 0) {
            if (!file.delete() && file.exists()) {
                log.warn("cannot delete dead letter file {}, truncating instead", file);
                truncate();
            }
            return;
        }
        File oldest = backup(maxBackups);
        if (oldest.exists() && !oldest.delete()) {
            log.warn("cannot delete dead letter backup {}", oldest);
        }
        for (int i = maxBackups - 1; i >= 1; i--) {
            File from = backup(i);
            if (from.exists() && !from.renameTo(backup(i + 1))) {
                log.warn("cannot rotate dead letter backup {} -> {}", from, backup(i + 1));
            }
        }
        if (!file.renameTo(backup(1))) {
            // 轮转失败不能放任文件无界增长：退化为截断，至少保留限额内的事件。
            log.warn("cannot rotate dead letter file {} -> {}, truncating instead", file, backup(1));
            truncate();
        }
    }

    private void truncate() {
        try {
            OutputStream out = new FileOutputStream(file, false);
            out.close();
        } catch (IOException e) {
            log.error("cannot truncate dead letter file {}", file, e);
        }
    }

    private File backup(int index) {
        return new File(file.getPath() + "." + index);
    }

    private void incrementCount() {
        if (metrics == null) {
            return;
        }
        try {
            metrics.increment("audit.deadletter.count",
                    Collections.singletonMap("storage", "file"));
        } catch (RuntimeException e) {
            log.warn("audit metrics increment failed", e);
        }
    }
}
