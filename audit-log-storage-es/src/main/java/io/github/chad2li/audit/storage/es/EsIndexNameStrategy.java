package io.github.chad2li.audit.storage.es;

/**
 * 审计索引名策略。默认实现为 {@link TemplateEsIndexNameStrategy}，业务可注册同名 Bean 覆盖。
 */
public interface EsIndexNameStrategy {
    /**
     * 解析最终索引名（必须已包含租户信息）。
     *
     * @param context 解析上下文
     * @return 合法的 ES 索引名
     */
    String resolve(EsIndexNameContext context);

    /** 是否为动态策略（随事件时间或租户生成多个索引名）。 */
    default boolean dynamic() {
        return false;
    }

    /** 动态策略的基础名，用于模板名与默认 ILM 策略名。 */
    default String baseName() {
        return null;
    }

    /** 动态策略的模板匹配与清理通配模式，需以 {@code *} 结尾。 */
    default String indexPattern() {
        return null;
    }

    /** 动态且 auto-create-index=true 时的查询别名。 */
    default String aliasOf(EsIndexNameContext context, String resolvedIndex) {
        return null;
    }
}
