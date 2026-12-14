package io.github.chad2li.audit.core.engine;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一行被 SQL 修改前后的数据：
 * <ul>
 *   <li>original：变更前完整行（INSERT 为空）</li>
 *   <li>updated：变更后完整行（DELETE 为空）</li>
 *   <li>changed：发生变化/插入的列值（DELETE 为空）</li>
 * </ul>
 */
public class DbRowChange {
    private final String table;
    private final String operation;
    private final Map<String, Object> original;
    private final Map<String, Object> updated;
    private final Map<String, Object> changed;

    public DbRowChange(String table, String operation, Map<String, Object> original,
                       Map<String, Object> updated, Map<String, Object> changed) {
        this.table = table;
        this.operation = operation;
        this.original = original == null ? new LinkedHashMap<String, Object>() : original;
        this.updated = updated == null ? new LinkedHashMap<String, Object>() : updated;
        this.changed = changed == null ? new LinkedHashMap<String, Object>() : changed;
    }

    public String getTable() { return table; }
    public String getOperation() { return operation; }
    public Map<String, Object> getOriginal() { return original; }
    public Map<String, Object> getUpdated() { return updated; }
    public Map<String, Object> getChanged() { return changed; }
}
