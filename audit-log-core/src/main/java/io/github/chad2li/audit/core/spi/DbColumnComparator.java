package io.github.chad2li.audit.core.spi;

import java.util.Map;
import java.util.Set;

/**
 * 可通过 Spring 自动发现并批量注册的比较器。
 *
 * <p>{@link #bindings()} 返回“表名 → 由本比较器负责的列集合”。每个列都会在运行期
 * 独立调用 {@link #compare(DbValueContext)}；SDK 不做分组，也不额外调用支持性判断。
 * 表名或列名使用 {@code "*"} 表示通配。同一个 {@code (table, column)} 被两个不同
 * 比较器声明时会在启动阶段直接失败。</p>
 */
public interface DbColumnComparator extends DbValueComparator {
    Map<String, Set<String>> bindings();
}
