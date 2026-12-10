package io.github.chad2li.audit.core.spi;

public interface AuditConfigSource {
    String name();
    default int order() { return 100; }
    AuditSnapshot load();
    default boolean refreshable() { return false; }
    default void refresh() { }
}
