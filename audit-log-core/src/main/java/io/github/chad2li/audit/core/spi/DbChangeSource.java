package io.github.chad2li.audit.core.spi;

import io.github.chad2li.audit.core.model.MethodInfo;

import java.util.Map;
import java.util.Set;

public interface DbChangeSource {
    boolean supports(MethodInfo method);

    void begin(MethodInfo method, Set<String> tables);

    default void begin(MethodInfo method, Map<String, DbLogTableConfig> tables) {
        begin(method, tables.keySet());
    }

    DbChanges drain(MethodInfo method);
}
