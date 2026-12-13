package io.github.chad2li.audit.core.dispatch;

import io.github.chad2li.audit.core.model.AuditEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DirectAuditDispatcherTest {

    @Test
    void dispatchDoesNotRetainEventsByDefault() {
        List<AuditEvent> written = new ArrayList<AuditEvent>();
        DirectAuditDispatcher dispatcher = new DirectAuditDispatcher(written::addAll);
        AuditEvent event = new AuditEvent();

        dispatcher.dispatch(event);

        assertEquals(Collections.singletonList(event), written);
        assertTrue(dispatcher.events().isEmpty());
    }

    @Test
    void retainsEventsOnlyWhenExplicitlyEnabled() {
        DirectAuditDispatcher dispatcher = new DirectAuditDispatcher(events -> { }, 2);
        AuditEvent first = new AuditEvent();
        AuditEvent second = new AuditEvent();
        AuditEvent third = new AuditEvent();

        dispatcher.dispatch(first);
        dispatcher.dispatch(second);
        dispatcher.dispatch(third);

        assertEquals(Arrays.asList(first, second), dispatcher.events());
    }

    @Test
    void storeFailureGoesToFailureHandler() {
        List<AuditEvent> failed = new ArrayList<AuditEvent>();
        List<Throwable> errors = new ArrayList<Throwable>();
        DirectAuditDispatcher dispatcher = new DirectAuditDispatcher(
                events -> { throw new IllegalStateException("db down"); },
                (event, error) -> { failed.add(event); errors.add(error); });
        AuditEvent event = new AuditEvent();

        assertDoesNotThrow(() -> dispatcher.dispatch(event));

        assertEquals(Collections.singletonList(event), failed);
        assertEquals("db down", errors.get(0).getMessage());
    }

    @Test
    void failureHandlerExceptionDoesNotEscape() {
        DirectAuditDispatcher dispatcher = new DirectAuditDispatcher(
                events -> { throw new IllegalStateException("db down"); },
                (event, error) -> { throw new IllegalStateException("dead letter down"); });

        assertDoesNotThrow(() -> dispatcher.dispatch(new AuditEvent()));
    }
}
