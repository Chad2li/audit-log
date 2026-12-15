/**
 * 审计核心领域模型、SPI、快照编译、引擎与投递。
 *
 * <p><b>依赖边界：</b>{@code core} 不依赖 Spring Boot，仅依赖 Spring 基础库：</p>
 * <ul>
 *   <li>{@code aop} 包是 Spring AOP/AspectJ 适配层，暴露 {@code Advisor} 与 {@code MethodInterceptor}；</li>
 *   <li>{@code engine.AuditEventPublisher} 是 Spring {@code TransactionSynchronization} 事务适配；</li>
 *   <li>{@code spel} 与 {@code config} 使用 Spring Expression/Jackson 做表达式解析与白名单调用。</li>
 * </ul>
 * <p>其余领域模型、SPI、快照、匹配、投递均只依赖 JDK/Jackson/SLF4J。业务若需最小依赖，
 * 可直接依赖 core 的 SPI/模型，不启用 aop 与 autoconfigure 模块。</p>
 */
package io.github.chad2li.audit.core;
