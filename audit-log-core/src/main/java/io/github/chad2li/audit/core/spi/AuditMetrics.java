package io.github.chad2li.audit.core.spi;

public interface AuditMetrics {
    default void increment(String name) { }
    default void record(String name, long millis) { }
}
