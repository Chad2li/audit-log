package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.model.MethodInfo;

import java.util.Collections;
import java.util.Map;

/**
 * 列级值比较器的上下文。SDK 会传入当前行更新前后的完整数据，
 * 比较器可以读取任意列（例如密文对应的 IV、币种、单位等）。
 */
public final class DbValueContext {
    private final String table;
    private final String column;
    private final Map<String, Object> originalRow;
    private final Map<String, Object> updatedRow;
    private final MethodInfo method;
    private final DbLogTableConfig tableConfig;

    public DbValueContext(String table, String column, Map<String, Object> originalRow,
                          Map<String, Object> updatedRow, MethodInfo method,
                          DbLogTableConfig tableConfig) {
        this.table = table;
        this.column = column;
        this.originalRow = originalRow == null
                ? Collections.<String, Object>emptyMap()
                : Collections.unmodifiableMap(originalRow);
        this.updatedRow = updatedRow == null
                ? Collections.<String, Object>emptyMap()
                : Collections.unmodifiableMap(updatedRow);
        this.method = method;
        this.tableConfig = tableConfig;
    }

    public String getTable() { return table; }

    /** 当前正在比较的列（注册时绑定的列）。 */
    public String getColumn() { return column; }

    public Map<String, Object> getOriginalRow() { return originalRow; }

    public Map<String, Object> getUpdatedRow() { return updatedRow; }

    public Object getOriginalValue(String column) { return originalRow.get(column); }

    public Object getUpdatedValue(String column) { return updatedRow.get(column); }

    public MethodInfo getMethod() { return method; }

    public DbLogTableConfig getTableConfig() { return tableConfig; }
}
