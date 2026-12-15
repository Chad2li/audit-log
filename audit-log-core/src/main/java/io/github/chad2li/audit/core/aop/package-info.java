/**
 * Spring AOP 适配层：切点构造（{@code AuditAdvisorFactory}）、包边界匹配（{@code AuditPackages}）
 * 与软拦截（{@code AuditMethodInterceptor}）。本包依赖 spring-aop/spring-core，但除该包外
 * core 的业务引擎与 SPI 不依赖 AOP。
 */
package io.github.chad2li.audit.core.aop;
