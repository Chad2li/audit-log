package io.github.chad2li.audit.core.spi;

/**
 * 审计存储实现向自动配置暴露的公开扩展点。
 *
 * <p>第三方存储模块可实现该接口并注册为 Spring Bean；自动配置按 {@link #id()} 绑定
 * {@link #store()} 与 {@link #cleaner()}，不再依赖具体实现类型判断。多个 provider
 * 同时提供可用 store 时启动失败（除非业务显式定义唯一的 {@link AuditStore} Bean）。</p>
 */
public interface AuditStorageProvider {

    /** 稳定且唯一的提供者标识，例如 {@code db}、{@code es} 或自定义值。 */
    String id();

    /** 返回存储实现；当前不可用时返回 {@code null} 并通过 {@link #unavailableReason()} 说明原因。 */
    AuditStore store();

    /** 返回与该存储配套的清理器；没有清理能力时返回 {@code null}。 */
    AuditCleaner cleaner();

    /** 当 {@link #store()} 为 {@code null} 时返回可读的不可用原因；未声明实现时返回 {@code null}。 */
    String unavailableReason();
}
