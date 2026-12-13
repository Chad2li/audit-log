package io.github.chad2li.audit.core.spi;

import java.util.Map;

/**
 * 审计指标出口。带标签的方法都有默认实现，旧实现只覆盖无标签方法即可继续工作。
 */
public interface AuditMetrics {
    default void increment(String name) { }

    default void record(String name, long millis) { }

    /** 计数指标；tags 为只读标签集合。默认回退到无标签计数。 */
    default void increment(String name, Map<String, String> tags) {
        increment(name);
    }

    /** 耗时指标（毫秒）；默认回退到无标签记录。 */
    default void record(String name, long millis, Map<String, String> tags) {
        record(name, millis);
    }

    /** 瞬时值指标；默认按数值记录，旧实现无需处理。 */
    default void gauge(String name, long value, Map<String, String> tags) {
        record(name, value);
    }
}
