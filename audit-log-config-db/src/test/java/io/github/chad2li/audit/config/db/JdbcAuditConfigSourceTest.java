package io.github.chad2li.audit.config.db;

import io.github.chad2li.audit.core.config.RuleConfigParser;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcAuditConfigSourceTest {
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:cfg_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("audit-log-mysql.sql")).execute(ds);
        jdbc = new JdbcTemplate(ds);
        jdbc.update("INSERT INTO audit_item (tenant_id, priority, item_code, module, title_spel, revision) "
                + "VALUES ('', 10, 'LOGIN', '用户中心', '#collect.name', 1)");
        jdbc.update("INSERT INTO audit_item (tenant_id, priority, item_code, module, revision) "
                + "VALUES ('t1', 5, 'LOGIN', '租户用户', 2)");
        jdbc.update("INSERT INTO audit_rule (tenant_id, rule_code, item_id, priority, target_type, "
                + "condition_json, collect_json, revision) VALUES ('', 'R1', 1, 10, 'METHOD', "
                + "'{\"classPattern\":\"com.demo.*Service\",\"methodPattern\":\"login*\"}', "
                + "'{\"name\":\"#args[0]\"}', 1)");
        jdbc.update("INSERT INTO audit_rule (tenant_id, rule_code, item_id, priority, target_type, "
                + "condition_json, collect_json, revision) VALUES ('t1', 'R1', 2, 5, 'METHOD', "
                + "'{\"classPattern\":\"com.demo.*Service\",\"methodPattern\":\"login*\"}', '{}', 2)");
        jdbc.update("INSERT INTO audit_rule (tenant_id, rule_code, item_id, priority, target_type, "
                + "condition_json, collect_json, revision) VALUES ('', 'T_USER_CHANGE', 1, 20, 'DB', "
                + "'{\"table\":\"t_user\",\"operations\":[\"UPDATE\"]}', '{\"maxRows\":50}', 3)");
    }

    @Test
    void loadsDefaultAndTenantRules() {
        AuditSnapshot snapshot = new JdbcAuditConfigSource(jdbc).load();
        assertEquals(2, snapshot.defaultRules().size());
        assertEquals(1, snapshot.tenantRules().get("t1").size());
        assertEquals(2, snapshot.items().size());
        assertEquals(3L, snapshot.revision());

        AuditRule rule = snapshot.defaultRules().get(0);
        assertEquals("R1", rule.getRuleCode());
        assertEquals(AuditRule.TargetType.METHOD, rule.getTargetType());
        assertTrue(rule.getConditionJson().contains("classPattern"));
        assertTrue(rule.getCollectJson().contains("name"));

        AuditRule dbRule = snapshot.defaultRules().get(1);
        assertEquals(AuditRule.TargetType.DB, dbRule.getTargetType());
        assertEquals("t_user", RuleConfigParser.parseDb(dbRule).getTable());
        assertEquals(Integer.valueOf(50), RuleConfigParser.parseDbCollect(dbRule).getMaxRows());
    }

    @Test
    void loadsDisabledTenantOverrideSoItCanSuppressDefaultRule() {
        jdbc.update("INSERT INTO audit_item (tenant_id, priority, item_code, module, revision, enabled) "
                + "VALUES ('t2', 5, 'LOGIN', '租户禁用', 3, 0)");
        jdbc.update("INSERT INTO audit_rule (tenant_id, rule_code, item_id, priority, target_type, "
                + "condition_json, collect_json, revision, enabled) VALUES ('t2', 'R1', 3, 5, 'METHOD', "
                + "'{\"classPattern\":\"com.demo.*Service\"}', '{}', 3, 0)");

        AuditSnapshot snapshot = new JdbcAuditConfigSource(jdbc).load();

        assertEquals(1, snapshot.tenantRules().get("t2").size());
        assertTrue(!snapshot.tenantRules().get("t2").get(0).isEnabled());
        assertEquals(3, snapshot.items().size());
    }

    @Test
    void invalidTargetTypeFailsWithRowIdentifier() {
        jdbc.update("INSERT INTO audit_rule (tenant_id, rule_code, item_id, priority, target_type, "
                + "condition_json, collect_json, revision) "
                + "VALUES ('', 'BAD_TYPE', 1, 10, 'method', '{}', '{}', 9)");

        AuditConfigException error = assertThrows(AuditConfigException.class,
                () -> new JdbcAuditConfigSource(jdbc).load());

        assertTrue(error.getMessage().contains("BAD_TYPE"), error.getMessage());
        assertTrue(error.getMessage().contains("method"), error.getMessage());
    }

    @Test
    void rawJsonIsPreservedForSnapshotValidation() {
        jdbc.update("INSERT INTO audit_rule (tenant_id, rule_code, item_id, priority, target_type, "
                + "condition_json, collect_json, revision) "
                + "VALUES ('', 'BAD_JSON', 1, 10, 'DB', '{\"table\":\"t_user\"}', '{\"maskColumns\":{}}', 9)");

        AuditSnapshot snapshot = new JdbcAuditConfigSource(jdbc).load();
        AuditRule bad = snapshot.defaultRules().get(snapshot.defaultRules().size() - 1);
        assertEquals("BAD_JSON", bad.getRuleCode());
        assertEquals("{\"maskColumns\":{}}", bad.getCollectJson());
    }
}
