package io.github.chad2li.audit.storage.es;

/** Elasticsearch 访问失败。 */
public class EsAuditClientException extends RuntimeException {
    public EsAuditClientException(String message) {
        super(message);
    }

    public EsAuditClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
