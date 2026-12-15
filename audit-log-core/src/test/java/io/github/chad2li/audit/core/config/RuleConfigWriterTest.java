package io.github.chad2li.audit.core.config;

import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleConfigWriterTest {
    @Test
    void dbConditionRoundTripsThroughParser() {
        AuditRule rule = new AuditRule();
        DbRuleConfig config = RuleConfigParser.buildDbConfig("t_user",
                Arrays.asList("INSERT", "UPDATE"), "status='A'", rule);

        String json = RuleConfigWriter.writeDbCondition(config);
        rule.setConditionJson(json);
        DbRuleConfig parsed = RuleConfigParser.parseDb(rule);

        assertEquals("t_user", parsed.getTable());
        assertEquals(Arrays.asList("INSERT", "UPDATE"), parsed.getOperations());
        assertEquals("status='A'", parsed.getCondition());
    }

    @Test
    void dbCollectRoundTripsThroughParserAndCompiles() {
        AuditRule rule = new AuditRule();
        DbCollectConfig config = RuleConfigParser.buildDbCollectConfig(
                Arrays.asList("id", "name"), Arrays.asList("secret"), "id", 50,
                Arrays.asList("id", "name"), rule);

        String json = RuleConfigWriter.writeDbCollect(config);
        rule.setCollectJson(json);
        DbCollectConfig parsed = RuleConfigParser.parseDbCollect(rule);
        assertEquals(Arrays.asList("id", "name"), parsed.getIncludeColumns());
        assertEquals(Arrays.asList("secret"), parsed.getIgnoreColumns());
        assertEquals("id", parsed.getPrimaryKey());
        assertEquals(Integer.valueOf(50), parsed.getMaxRows());

        assertEquals(Arrays.asList("id", "name"), parsed.getTargetKeys());
        CompiledCollectConfig compiled = CompiledCollectConfig.parse(
                "{\"note\":\"#args[0]\",\"targetKeys\":{\"id\":\"#args[0].id\"}}", rule);
        Map<String, String> targetKeys = compiled.targetKeys();
        assertEquals("#args[0].id", targetKeys.get("id"));
        assertEquals("#args[0]", compiled.values().get("note"));
    }
}
