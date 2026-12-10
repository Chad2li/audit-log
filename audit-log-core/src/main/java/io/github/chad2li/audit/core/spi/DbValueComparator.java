package io.github.chad2li.audit.core.spi;

import java.util.Set;

/**
 * 列级值比较器。注册到 {@code (table, column)} 后，该列不再使用默认相等比较，
 * 而是由本接口决定是否变更以及要记录哪些字段。
 *
 * <p>典型场景：同一个逻辑值由多列共同表示（例如密文 + 随机盐/IV、金额 + 币种、
 * 拆分存储的大字段等）。实现可以从 {@link DbValueContext} 读取整行，因此不限于
 * 比较当前列本身。</p>
 *
 * <p>{@link #compare(DbValueContext)} 返回本次需要写入审计 diff 的字段名集合：
 * 空集合表示未变化；非空集合中的字段由 SDK 自动从 original/updated 行取值。
 * 比较器抛异常时，SDK 按“当前列已变更”处理。</p>
 */
public interface DbValueComparator {
    Set<String> compare(DbValueContext context);
}
