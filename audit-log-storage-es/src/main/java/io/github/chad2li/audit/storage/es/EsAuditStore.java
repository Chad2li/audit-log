package io.github.chad2li.audit.storage.es;

import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.spi.AuditStore;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 把审计事件写入 Elasticsearch，支持动态索引名与租户隔离。 */
public class EsAuditStore implements AuditStore {
    private final EsAuditClient client;
    private final EsAuditProperties properties;
    private final EsIndexNameStrategy strategy;
    private final EsIndexLifecycle indexLifecycle;

    public EsAuditStore(EsAuditClient client, EsAuditProperties properties) {
        this(client, properties, new TemplateEsIndexNameStrategy(properties), 180);
    }

    public EsAuditStore(EsAuditClient client, EsAuditProperties properties,
                        EsIndexNameStrategy strategy, int retentionDays) {
        if (client == null) {
            throw new IllegalArgumentException("EsAuditClient must not be null");
        }
        if (properties == null) {
            throw new IllegalArgumentException("EsAuditProperties must not be null");
        }
        this.client = client;
        this.properties = properties;
        this.strategy = strategy == null ? new TemplateEsIndexNameStrategy(properties) : strategy;
        validateStrategyConfig();
        this.indexLifecycle = new EsIndexLifecycle(client, properties, this.strategy, retentionDays,
                EsAuditMapping.load(), EsAuditMapping.loadMappings());
    }

    private void validateStrategyConfig() {
        if (!strategy.dynamic()) {
            return;
        }
        if (strategy.indexPattern() == null || strategy.indexPattern().isEmpty()
                || !strategy.indexPattern().endsWith("*")
                || !EsIndexNames.isValidPattern(strategy.indexPattern())) {
            throw new IllegalArgumentException(
                    "dynamic EsIndexNameStrategy must provide an indexPattern ending with *");
        }
        if (properties.isAutoCreateIndex()) {
            if (strategy.baseName() == null || !EsIndexNames.isValidIndexName(strategy.baseName())) {
                throw new IllegalArgumentException(
                        "dynamic EsIndexNameStrategy must provide a valid baseName");
            }
        }
    }

    @Override
    public void write(List<AuditEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        Map<String, IndexGroup> groups = new LinkedHashMap<String, IndexGroup>();
        for (AuditEvent event : events) {
            if (event == null) {
                throw new IllegalArgumentException("AuditEvent must not be null");
            }
            EsIndexNameContext context = new EsIndexNameContext(properties.getIndex(),
                    event.getTenantId(), event.getCreatedAt());
            String index = strategy.resolve(context);
            validateName(index, "index", context.getTenantId());
            String alias = strategy.dynamic() ? strategy.aliasOf(context, index) : null;
            if (strategy.dynamic() && alias == null && properties.isAutoCreateIndex()) {
                throw new IllegalArgumentException(
                        "dynamic EsIndexNameStrategy must provide an alias for index " + index);
            }
            if (alias != null) {
                validateName(alias, "alias", context.getTenantId());
            }
            IndexGroup group = groups.get(index);
            if (group == null) {
                group = new IndexGroup(index, alias);
                groups.put(index, group);
            } else if (alias != null && group.alias != null && !alias.equals(group.alias)) {
                throw new IllegalArgumentException("resolved index " + index
                        + " maps to multiple aliases: " + group.alias + " and " + alias);
            }
            group.events.add(event);
        }
        for (IndexGroup group : groups.values()) {
            List<EsAuditDocument> documents = EsAuditDocumentMapper.toDocuments(group.events);
            indexLifecycle.ensureIndex(group.index, group.alias);
            try {
                client.bulkIndex(group.index, documents);
            } catch (RuntimeException e) {
                indexLifecycle.evict(group.index);
                throw e;
            }
        }
    }

    private static void validateName(String name, String label, String tenantId) {
        if (!EsIndexNames.isValidIndexName(name)) {
            throw new IllegalArgumentException("invalid elasticsearch " + label + " name: " + name);
        }
        if (tenantId != null && !tenantId.isEmpty()
                && !EsIndexNames.containsTenantBoundary(name, tenantId)) {
            throw new IllegalArgumentException("elasticsearch " + label + " name " + name
                    + " does not contain tenant boundary for tenant: " + tenantId);
        }
    }

    private static final class IndexGroup {
        final String index;
        final String alias;
        final List<AuditEvent> events = new ArrayList<AuditEvent>();

        IndexGroup(String index, String alias) {
            this.index = index;
            this.alias = alias;
        }
    }
}
