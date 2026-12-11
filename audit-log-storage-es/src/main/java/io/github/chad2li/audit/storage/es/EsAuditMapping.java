package io.github.chad2li.audit.storage.es;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** 加载 classpath 上的建索引请求体。 */
public final class EsAuditMapping {
    private static final String RESOURCE = "es/audit-log-mapping.json";

    private static volatile String cached;

    private EsAuditMapping() {
    }

    public static String load() {
        String value = cached;
        if (value == null) {
            value = readResource();
            cached = value;
        }
        return value;
    }

    private static String readResource() {
        InputStream in = EsAuditMapping.class.getClassLoader().getResourceAsStream(RESOURCE);
        if (in == null) {
            throw new IllegalStateException("missing classpath resource: " + RESOURCE);
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("failed to read classpath resource: " + RESOURCE, e);
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }
}
