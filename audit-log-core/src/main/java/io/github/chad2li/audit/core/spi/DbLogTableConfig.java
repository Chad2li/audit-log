package io.github.chad2li.audit.core.spi;

public class DbLogTableConfig {
    public static final int DEFAULT_MAX_ROWS = 100;
    public static final int MAX_ROWS = 10000;

    private final String primaryKey;
    private final int maxRows;

    public DbLogTableConfig() {
        this("id", DEFAULT_MAX_ROWS);
    }

    public DbLogTableConfig(String primaryKey, int maxRows) {
        this.primaryKey = primaryKey == null || primaryKey.trim().isEmpty() ? "id" : primaryKey.trim();
        this.maxRows = clampMaxRows(maxRows);
    }

    public static int clampMaxRows(int maxRows) {
        if (maxRows <= 0) {
            return DEFAULT_MAX_ROWS;
        }
        return Math.min(maxRows, MAX_ROWS);
    }

    public String getPrimaryKey() { return primaryKey; }
    public int getMaxRows() { return maxRows; }
}
