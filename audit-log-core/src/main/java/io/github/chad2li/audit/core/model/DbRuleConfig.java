package io.github.chad2li.audit.core.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** DB 规则 condition_json 的解析结果。 */
public class DbRuleConfig {
    public static final String INSERT = "INSERT";
    public static final String UPDATE = "UPDATE";
    public static final String DELETE = "DELETE";
    public static final List<String> ALL_OPERATIONS =
            Arrays.asList(INSERT, UPDATE, DELETE);

    private String table;
    private List<String> operations = new ArrayList<String>(ALL_OPERATIONS);
    private String condition;

    public String getTable() { return table; }
    public void setTable(String table) { this.table = table; }
    public List<String> getOperations() { return operations; }
    public void setOperations(List<String> operations) {
        this.operations = operations == null ? new ArrayList<String>(ALL_OPERATIONS) : operations;
    }
    public boolean accepts(String operation) {
        return operation != null && operations.contains(operation);
    }
    public String getCondition() { return condition; }
    public void setCondition(String condition) { this.condition = condition; }
}
