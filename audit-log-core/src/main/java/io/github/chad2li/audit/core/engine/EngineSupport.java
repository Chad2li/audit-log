package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * METHOD/DB 引擎共用的支撑能力：快照读取与 SpEL 缓存版本同步、上下文主体、
 * 字段裁剪、指标计数。避免两个引擎各自维护同一套逻辑。
 */
final class EngineSupport {
    private final SnapshotManager snapshots;
    private final SpelSandbox sandbox;
    private final AuditContextProvider contextProvider;
    private final AuditMetrics metrics;
    private final Logger log;

    EngineSupport(SnapshotManager snapshots, SpelSandbox sandbox,
                  AuditContextProvider contextProvider, AuditMetrics metrics, Logger log) {
        this.snapshots = snapshots;
        this.sandbox = sandbox;
        this.contextProvider = contextProvider;
        this.metrics = metrics;
        this.log = log;
    }

    CompiledSnapshot snapshot() {
        CompiledSnapshot snapshot = snapshots == null ? null : snapshots.current();
        if (snapshot != null && sandbox != null) {
            // 快照缓存失效统一下沉到 SpelSandbox 版本订阅
            sandbox.useSnapshot(snapshot.revision());
        }
        return snapshot;
    }

    AuditSubject subject() {
        if (contextProvider == null) {
            return new AuditSubject();
        }
        AuditSubject subject = contextProvider.current();
        return subject == null ? new AuditSubject() : subject;
    }

    Map<String, Object> subjectMap(AuditSubject subject) {
        Map<String, Object> map = new HashMap<String, Object>();
        if (subject == null) {
            return map;
        }
        map.put("tenantId", subject.getTenantId());
        map.put("operatorId", subject.getOperatorId());
        map.put("operatorName", subject.getOperatorName());
        map.put("traceId", subject.getTraceId());
        map.put("requestId", subject.getRequestId());
        map.put("ip", subject.getIp());
        map.put("userAgent", subject.getUserAgent());
        if (subject.getAttributes() != null) {
            map.putAll(subject.getAttributes());
        }
        return map;
    }

    String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    String nonNull(String value) {
        return value == null ? "" : value;
    }

    void count(String name) {
        if (metrics == null) {
            return;
        }
        try {
            metrics.increment(name);
        } catch (RuntimeException e) {
            log.warn("audit metrics increment failed, name={}", name, e);
        }
    }

    void countTagged(String name, String... keyValues) {
        if (metrics == null) {
            return;
        }
        try {
            Map<String, String> tags = new HashMap<String, String>();
            for (int i = 0; i + 1 < keyValues.length; i += 2) {
                tags.put(keyValues[i], keyValues[i + 1]);
            }
            metrics.increment(name, Collections.unmodifiableMap(tags));
        } catch (RuntimeException e) {
            log.warn("audit metrics increment failed, name={}", name, e);
        }
    }
}
