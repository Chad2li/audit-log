package io.github.chad2li.audit.core.spi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DbChanges {
    private final Map<String, List<RowDiff>> tables = new LinkedHashMap<String, List<RowDiff>>();
    private final Map<String, String> skipped = new LinkedHashMap<String, String>();

    public Map<String, List<RowDiff>> getTables() { return tables; }
    public Map<String, String> getSkipped() { return skipped; }
    public boolean isEmpty() { return tables.isEmpty() && skipped.isEmpty(); }

    public void addRow(String table, RowDiff row) {
        List<RowDiff> rows = tables.get(table);
        if (rows == null) { rows = new ArrayList<RowDiff>(); tables.put(table, rows); }
        rows.add(row);
    }
    public void skip(String table, String reason) { skipped.put(table, reason); }

    public static class RowDiff {
        private Map<String, Object> original = new LinkedHashMap<String, Object>();
        private Map<String, Object> update = new LinkedHashMap<String, Object>();

        public Map<String, Object> getOriginal() { return original; }
        public void setOriginal(Map<String, Object> original) { this.original = original == null ? new LinkedHashMap<String, Object>() : original; }
        public Map<String, Object> getUpdate() { return update; }
        public void setUpdate(Map<String, Object> update) { this.update = update == null ? new LinkedHashMap<String, Object>() : update; }
    }
}
