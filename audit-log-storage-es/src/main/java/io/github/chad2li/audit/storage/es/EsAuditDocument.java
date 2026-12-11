package io.github.chad2li.audit.storage.es;

import java.util.Map;

/** 一条待写入 ES 的文档：id 与 source。 */
public final class EsAuditDocument {
    private final String id;
    private final Map<String, Object> source;

    public EsAuditDocument(String id, Map<String, Object> source) {
        this.id = id;
        this.source = source;
    }

    public String getId() {
        return id;
    }

    public Map<String, Object> getSource() {
        return source;
    }
}
