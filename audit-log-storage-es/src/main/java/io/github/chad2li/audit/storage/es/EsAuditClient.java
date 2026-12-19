package io.github.chad2li.audit.storage.es;

import java.util.Collections;
import java.util.List;

/**
 * Elasticsearch 访问抽象。
 *
 * <p>只使用 JDK 类型与本项目类型，不出现任何 ES 客户端类型，业务可以用任意版本的客户端实现。
 * 所有失败都应抛出 {@link EsAuditClientException}，由 core 的投递器负责重试与死信。</p>
 */
public interface EsAuditClient {
    /**
     * 批量写入。文档 id 已由调用方设置，实现必须使用 index（覆盖）语义，保证重试幂等。
     *
     * @param index    索引名
     * @param documents 待写入文档
     */
    void bulkIndex(String index, List<EsAuditDocument> documents);

    /**
     * 删除 {@code createdAt < cutoffEpochMillis} 的文档。
     *
     * @param index              索引名
     * @param cutoffEpochMillis  截止时间（epoch millis，不含）
     * @param maxDocs            单次最多删除数量，{@code <= 0} 表示不限制
     * @return 实际删除数量
     */
    long deleteByCreatedAtBefore(String index, long cutoffEpochMillis, int maxDocs);

    /**
     * 与 {@link #deleteByCreatedAtBefore} 相同，但返回版本冲突等结构化信息。
     *
     * <p>默认实现兼容旧客户端：只调用旧方法并报告零冲突。实现方应在 delete-by-query
     * 出现 failures、search failures 或超时时抛出 {@link EsAuditClientException}。</p>
     */
    default EsDeleteResult deleteByCreatedAtBeforeDetailed(String index, long cutoffEpochMillis, int maxDocs) {
        return EsDeleteResult.deletedOnly(deleteByCreatedAtBefore(index, cutoffEpochMillis, maxDocs));
    }

    /**
     * 判断索引是否存在。
     *
     * @param index 索引名
     * @return 存在返回 true
     */
    boolean indexExists(String index);

    /**
     * 创建索引。{@code createIndexBody} 是完整的建索引请求体（含 mappings）；
     * 索引已存在时视为成功，以支持多实例并发启动。
     *
     * @param index           索引名
     * @param createIndexBody 建索引请求体 JSON
     */
    void createIndex(String index, String createIndexBody);

    /** 判断 ILM 策略是否存在。 */
    default boolean ilmPolicyExists(String policyName) {
        throw unsupported("ilmPolicyExists");
    }

    /** 创建或更新 ILM 策略。 */
    default void putIlmPolicy(String policyName, String body) {
        throw unsupported("putIlmPolicy");
    }

    /** 创建或更新 composable 索引模板。 */
    default void putIndexTemplate(String templateName, String body) {
        throw unsupported("putIndexTemplate");
    }

    /** 幂等添加别名。 */
    default void putAlias(String index, String alias) {
        throw unsupported("putAlias");
    }

    /** 更新已存在索引的设置（用于补写 ILM 等）。 */
    default void putIndexSettings(String index, String body) {
        throw unsupported("putIndexSettings");
    }

    /**
     * 列出匹配模式的真实索引名（不含别名）。模式不含 {@code *} 时退化为精确存在检查；
     * 含通配符时旧实现默认不支持并抛 {@link UnsupportedOperationException}。
     */
    default List<String> listIndices(String pattern) {
        if (pattern == null || pattern.isEmpty()) {
            return Collections.emptyList();
        }
        if (pattern.indexOf('*') >= 0) {
            throw unsupported("listIndices with wildcard pattern: " + pattern);
        }
        return indexExists(pattern) ? Collections.singletonList(pattern) : Collections.<String>emptyList();
    }

    static UnsupportedOperationException unsupported(String operation) {
        return new UnsupportedOperationException("EsAuditClient does not support " + operation);
    }
}
