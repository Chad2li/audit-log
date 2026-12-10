package com.demo;

import io.github.chad2li.audit.config.annotation.AuditLog;
import org.springframework.stereotype.Service;

@Service
public class ScenarioService {
    private final UserMapper userMapper;

    public ScenarioService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @AuditLog(itemCode = "scenario.annotation", itemPriority = 50)
    public void priorityOnly() {
    }

    @AuditLog(itemCode = "scenario.default")
    public void tenantScoped() {
    }

    @AuditLog(itemCode = "scenario.beforeAfter", conditionBefore = "#args[0] != null",
            conditionAfter = "#result != null")
    public String shape(String name) {
        return name == null ? null : name.toUpperCase();
    }

    @AuditLog(itemCode = "scenario.spel", content = "'in:' + #collect.name",
            collect = "{\"name\":\"#args[0]\",\"length\":\"#result\"}")
    public int length(String text) {
        return text.length();
    }

    @AuditLog(itemCode = "scenario.fail")
    public void fail() {
        throw new IllegalStateException("boom");
    }

    @AuditLog(itemCode = "scenario.rollback")
    public void rollbackUpdate(Long id, String name) {
        userMapper.updateName(id, name);
    }
}
