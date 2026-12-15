/**
 * 审计执行引擎。{@code AuditEventPublisher} 使用 spring-tx 的 {@code TransactionSynchronization}
 * 将投递挂到事务提交/回滚后执行；该适配仅限此一个类，其余引擎逻辑不依赖 Spring。
 */
package io.github.chad2li.audit.core.engine;
