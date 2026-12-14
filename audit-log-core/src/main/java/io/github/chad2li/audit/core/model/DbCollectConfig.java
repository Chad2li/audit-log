package io.github.chad2li.audit.core.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** DB 规则 collect_json 的解析结果。 */
public class DbCollectConfig {
    public static final String DEFAULT_PRIMARY_KEY = "id";

    private List<String> includeColumns;
    private List<String> ignoreColumns;
    private String primaryKey = DEFAULT_PRIMARY_KEY;
    private Integer maxRows;
    private List<String> targetKeys;

    public List<String> getIncludeColumns() { return includeColumns; }
    public void setIncludeColumns(List<String> includeColumns) { this.includeColumns = includeColumns; }
    public List<String> getIgnoreColumns() { return ignoreColumns; }
    public void setIgnoreColumns(List<String> ignoreColumns) { this.ignoreColumns = ignoreColumns; }
    public String getPrimaryKey() { return primaryKey; }
    public void setPrimaryKey(String primaryKey) { this.primaryKey = primaryKey; }
    public Integer getMaxRows() { return maxRows; }
    public void setMaxRows(Integer maxRows) { this.maxRows = maxRows; }
    public List<String> getTargetKeys() {
        if (targetKeys == null || targetKeys.isEmpty()) {
            return Collections.singletonList(primaryKey == null || primaryKey.trim().isEmpty()
                    ? DEFAULT_PRIMARY_KEY : primaryKey);
        }
        return targetKeys;
    }
    public void setTargetKeys(List<String> targetKeys) { this.targetKeys = targetKeys; }

    public boolean includes(String column) {
        if (includeColumns != null && !includeColumns.contains(column)) {
            return false;
        }
        return ignoreColumns == null || !ignoreColumns.contains(column);
    }
}
