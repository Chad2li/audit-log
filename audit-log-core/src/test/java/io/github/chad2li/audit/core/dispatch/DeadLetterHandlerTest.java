package io.github.chad2li.audit.core.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeadLetterHandlerTest {
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private AuditEvent event(String id) {
        AuditEvent event = new AuditEvent();
        event.setEventId(id);
        event.setItemCode("LOGIN");
        event.setRuleCode("R1");
        event.setContent("登录");
        return event;
    }

    @Test
    void writesSingleLineJsonPerEvent(@TempDir File dir) throws IOException {
        File file = new File(dir, "dead.log");
        DeadLetterHandler handler = new DeadLetterHandler(file);

        handler.handle(event("e1"), new IllegalStateException("db down"));
        handler.handle(event("e2"), null);

        List<String> lines = Files.readAllLines(file.toPath(), UTF_8);
        assertEquals(2, lines.size());
        ObjectMapper mapper = new ObjectMapper();
        assertEquals("e1", mapper.readTree(lines.get(0)).get("eventId").asText());
        assertTrue(mapper.readTree(lines.get(0)).get("error").asText().contains("db down"));
        assertEquals("e2", mapper.readTree(lines.get(1)).get("eventId").asText());
    }

    @Test
    void rotatesWhenFileExceedsThreshold(@TempDir File dir) throws IOException {
        File file = new File(dir, "dead.log");
        DeadLetterHandler handler = new DeadLetterHandler(file, 300L, 2);

        for (int i = 0; i < 12; i++) {
            handler.handle(event("event-" + i), new IllegalStateException("failure"));
        }

        assertTrue(file.exists(), "current dead letter file must exist");
        assertTrue(new File(file.getPath() + ".1").exists(), "first backup must exist");
        List<String> current = Files.readAllLines(file.toPath(), UTF_8);
        assertTrue(current.size() < 12, "current file must have been rotated");
    }

    @Test
    void keepsAtMostConfiguredBackups(@TempDir File dir) {
        File file = new File(dir, "dead.log");
        DeadLetterHandler handler = new DeadLetterHandler(file, 120L, 2);

        for (int i = 0; i < 30; i++) {
            handler.handle(event("event-" + i), new IllegalStateException("failure"));
        }

        assertTrue(new File(file.getPath() + ".1").exists());
        assertTrue(new File(file.getPath() + ".2").exists());
        assertTrue(!new File(file.getPath() + ".3").exists(), "only configured backups are kept");
    }

    @Test
    void countsWrittenDeadLetters(@TempDir File dir) {
        File file = new File(dir, "dead.log");
        final AtomicInteger count = new AtomicInteger();
        AuditMetrics metrics = new AuditMetrics() {
            @Override public void increment(String name, Map<String, String> tags) {
                if ("audit.deadletter.count".equals(name)) {
                    count.incrementAndGet();
                }
            }
        };
        DeadLetterHandler handler = new DeadLetterHandler(file, 1024L, 1, metrics);

        handler.handle(event("e1"), null);
        handler.handle(event("e2"), null);

        assertEquals(2, count.get());
    }

    @Test
    void writeFailureDoesNotPropagate(@TempDir File dir) throws IOException {
        File parentIsFile = new File(dir, "not-a-dir");
        assertTrue(parentIsFile.createNewFile());
        File uncreatable = new File(parentIsFile, "dead.log");
        DeadLetterHandler handler = new DeadLetterHandler(uncreatable);

        assertDoesNotThrow(() -> handler.handle(event("e1"), null));
    }
}
