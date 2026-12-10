package io.github.chad2li.audit.core.spi;

public class DbLogTableConfig {
    public static final int DEFAULT_MAX_ROWS = 100;

    private final String primaryKey;
    private final int maxRows;

    public DbLogTableConfig() {
        this("id", DEFAULT_MAX_ROWS);
    }

    public DbLogTableConfig(String primaryKey, int maxRows) {
        this.primaryKey = primaryKey == null || primaryKey.trim().isEmpty() ? "id" : primaryKey.trim();
        this.maxRows = maxRows <= 0 ? DEFAULT_MAX_ROWS : maxRows;
    }

    public String getPrimaryKey() { return primaryKey; }
    public int getMaxRows() { return maxRows; }
}
