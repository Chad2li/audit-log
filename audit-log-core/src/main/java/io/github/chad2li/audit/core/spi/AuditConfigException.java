package io.github.chad2li.audit.core.spi;

public class AuditConfigException extends RuntimeException {
    public AuditConfigException(String message) { super(message); }
    public AuditConfigException(String message, Throwable cause) { super(message, cause); }
}
