package io.github.chad2li.audit.intercept.mybatis;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeliveryPolicy;
import io.github.chad2li.audit.core.engine.AuditEventPublisher;
import io.github.chad2li.audit.core.engine.RenderEngine;
import io.github.chad2li.audit.core.engine.TableAuditEngine;
import io.github.chad2li.audit.core.match.DbRuleMatcher;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.snapshot.DefaultAuditSnapshot;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.AuditSnapshot;
import io.github.chad2li.audit.core.spi.DbValueComparator;
import io.github.chad2li.audit.core.spi.DbValueComparatorRegistry;
import io.github.chad2li.audit.core.spi.DbValueContext;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MybatisDbChangeInterceptorTest {
    private static final String URL = "jdbc:h2:mem:audit_mybatis;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";

    private SqlSessionFactory factory;
    private SqlSession session;
    private TestMapper mapper;
    private DbValueComparatorRegistry registry;
    private final List<AuditEvent> events = Collections.synchronizedList(new ArrayList<AuditEvent>());
    private final List<String> metricNames = Collections.synchronizedList(new ArrayList<String>());
    private SnapshotManager manager;
    private TableAuditEngine engine;
    private MutableSource source;

    interface TestMapper {
        @Insert("INSERT INTO t_user(id, name, age) VALUES (#{id}, #{name}, #{age})")
        int insert(@Param("id") Long id, @Param("name") String name, @Param("age") Integer age);

        @Insert("<script>INSERT INTO t_user(id, name, age) VALUES "
                + "<foreach collection='list' item='u' separator=','>"
                + "(#{u.id}, #{u.name}, #{u.age})</foreach></script>")
        int insertBatch(@Param("list") List<Map<String, Object>> users);

        @Insert("INSERT INTO t_user(id, name, age) VALUES (#{userId}, #{userName}, #{userAge})")
        int insertNamed(@Param("userId") Long userId, @Param("userName") String userName,
                        @Param("userAge") Integer userAge);

        @Insert("INSERT INTO t_gen(name) VALUES (#{name})")
        @Options(useGeneratedKeys = true, keyProperty = "id")
        int insertGenerated(Map<String, Object> row);

        @Update("UPDATE t_user SET name = #{name}, age = #{age} WHERE id = #{id}")
        int update(@Param("id") Long id, @Param("name") String name, @Param("age") Integer age);

        @Update("UPDATE t_user SET age = #{age} WHERE name = #{name}")
        int updateAgeByName(@Param("name") String name, @Param("age") Integer age);

        @Update("UPDATE t_user SET age = age + 1 WHERE id IN (SELECT id FROM t_user)")
        int updateWithSubquery();

        @Delete("DELETE FROM t_user WHERE id = #{id}")
        int delete(@Param("id") Long id);

        @Delete("DELETE FROM t_user WHERE id IN (#{a}, #{b})")
        int deleteIn(@Param("a") Long a, @Param("b") Long b);

        @Update("UPDATE t_log SET msg = #{msg} WHERE code = #{code}")
        int updateLog(@Param("code") String code, @Param("msg") String msg);

        @Insert("INSERT INTO t_user(id, name, age, phone_cipher, phone_iv) "
                + "VALUES (#{id}, #{name}, #{age}, #{cipher}, #{iv})")
        int insertPhone(@Param("id") Long id, @Param("name") String name, @Param("age") Integer age,
                        @Param("cipher") String cipher, @Param("iv") String iv);

        @Update("UPDATE t_user SET phone_cipher = #{cipher}, phone_iv = #{iv} WHERE id = #{id}")
        int updatePhone(@Param("id") Long id, @Param("cipher") String cipher, @Param("iv") String iv);

        @Update("UPDATE t_uid SET name = #{name} WHERE uid = #{uid}")
        int updateUid(@Param("uid") Long uid, @Param("name") String name);

        @Update("UPDATE t_special SET name = #{name} WHERE `user-id` = #{userId}")
        int updateSpecial(@Param("userId") Long userId, @Param("name") String name);

        @Insert("INSERT INTO t_user(id, name, age) VALUES (#{req.id}, #{req.name}, #{req.age})")
        int insertNested(@Param("req") UserForm req);

        @Update("UPDATE t_user SET name = #{req.name}, age = #{req.age} WHERE id = #{req.id}")
        int updateNested(@Param("req") UserForm req);

        @Update("UPDATE t_user AS u SET name = #{name} WHERE u.id = #{id}")
        int updateWithAlias(@Param("id") Long id, @Param("name") String name);

        @Update("UPDATE t_user SET id = #{newId} WHERE id = #{oldId}")
        int updateId(@Param("oldId") Long oldId, @Param("newId") Long newId);

        @Update("UPDATE t_user SET name = #{name}, age = #{age} WHERE name = #{whereName}")
        int updateByWhereName(@Param("whereName") String whereName, @Param("name") String name,
                              @Param("age") Integer age);

        @Delete("DELETE FROM t_user WHERE age >= #{minAge}")
        int deleteByAge(@Param("minAge") Integer minAge);

        @Select("SELECT * FROM t_user WHERE id = #{id}")
        Map<String, Object> selectById(@Param("id") Long id);
    }

    public static class UserForm {
        private Long id;
        private String name;
        private Integer age;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public Integer getAge() { return age; }
        public void setAge(Integer age) { this.age = age; }
    }

    private static final class MutableSource implements AuditConfigSource {
        private volatile AuditSnapshot snapshot = new DefaultAuditSnapshot(0L,
                Collections.<AuditRule>emptyList(), Collections.<String, List<AuditRule>>emptyMap(),
                Collections.<Long, AuditItem>emptyMap());

        @Override public String name() { return "test"; }
        @Override public AuditSnapshot load() { return snapshot; }
        @Override public boolean refreshable() { return true; }
    }

    @BeforeEach
    void setUp() throws Exception {
        DriverManager.getConnection(URL, "sa", "").close();
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS t_user");
            statement.execute("DROP TABLE IF EXISTS t_log");
            statement.execute("DROP TABLE IF EXISTS t_uid");
            statement.execute("DROP TABLE IF EXISTS t_special");
            statement.execute("DROP TABLE IF EXISTS t_gen");
            statement.execute("CREATE TABLE t_user (id BIGINT PRIMARY KEY, name VARCHAR(64), age INT, "
                    + "phone_cipher VARCHAR(128), phone_iv VARCHAR(64))");
            statement.execute("CREATE TABLE t_log (code VARCHAR(64) PRIMARY KEY, msg VARCHAR(64))");
            statement.execute("CREATE TABLE t_uid (uid BIGINT PRIMARY KEY, id BIGINT, name VARCHAR(64))");
            statement.execute("CREATE TABLE t_special (`user-id` BIGINT PRIMARY KEY, id BIGINT, name VARCHAR(64))");
            statement.execute("CREATE TABLE t_gen (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(64))");
        }
        events.clear();
        metricNames.clear();
        registry = new DbValueComparatorRegistry();
        source = new MutableSource();
        manager = new SnapshotManager(Collections.<AuditConfigSource>singletonList(source));
        manager.refresh();
        SpelSandbox sandbox = new SpelSandbox();
        AuditContextProvider provider = new AuditContextProvider() {
            @Override public AuditSubject current() { return new AuditSubject(); }
        };
        AuditEventPublisher publisher = new AuditEventPublisher(new AuditDispatcher() {
            @Override public void dispatch(AuditEvent event) { events.add(event); }
        }, DeliveryPolicy.ALWAYS);
        AuditMetrics metrics = new AuditMetrics() {
            @Override public void increment(String name) { metricNames.add(name); }
            @Override public void increment(String name, Map<String, String> tags) { metricNames.add(name); }
        };
        engine = new TableAuditEngine(manager, new DbRuleMatcher(64, 100), sandbox,
                new RenderEngine(sandbox, metrics), provider, publisher, metrics);

        UnpooledDataSource dataSource = new UnpooledDataSource("org.h2.Driver", URL, "sa", "");
        Environment environment = new Environment("test", new JdbcTransactionFactory(), dataSource);
        Configuration configuration = new Configuration(environment);
        configuration.addMapper(TestMapper.class);
        configuration.addInterceptor(new MybatisDbChangeInterceptor(registry, engine));
        factory = new SqlSessionFactoryBuilder().build(configuration);
        session = factory.openSession();
        mapper = session.getMapper(TestMapper.class);
    }

    @AfterEach
    void tearDown() {
        session.close();
    }

    private void useRule(String table, String operations, String condition, String collect) {
        AuditItem item = new AuditItem();
        item.setId(1L);
        item.setItemCode("ITEM_" + table.toUpperCase());
        item.setModule("m");
        item.setPriority(1);
        item.setEnabled(true);
        AuditRule rule = new AuditRule();
        rule.setId(1L);
        rule.setRuleCode("R_" + table);
        rule.setItemId(1L);
        rule.setPriority(1);
        rule.setTargetType(AuditRule.TargetType.DB);
        rule.setEnabled(true);
        rule.setConditionJson("{\"table\":\"" + table + "\""
                + (operations == null ? "" : ",\"operations\":" + operations)
                + (condition == null ? "" : ",\"condition\":" + quote(condition)) + "}");
        rule.setCollectJson(collect == null ? "{}" : collect);
        Map<Long, AuditItem> items = new HashMap<Long, AuditItem>();
        items.put(1L, item);
        source.snapshot = new DefaultAuditSnapshot(1L, Collections.singletonList(rule),
                Collections.<String, List<AuditRule>>emptyMap(), items);
        manager.refresh();
    }

    private String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private void seed(long id, String name, int age) {
        mapper.insert(id, name, age);
        session.commit();
    }

    @Test
    void updateRecordsFullOriginalAndOnlyChangedColumns() {
        seed(1L, "alice", 20);
        useRule("t_user", null, null, null);

        assertEquals(1, mapper.update(1L, "alice", 21));
        session.commit();

        assertEquals(1, events.size());
        AuditEvent event = events.get(0);
        assertEquals(AuditEvent.TARGET_TYPE_DB, event.getTargetType());
        assertEquals(2, event.getContentSchemaVersion());
        Map<?, ?> original = (Map<?, ?>) event.getContentJson().get("original");
        assertEquals(1L, ((Number) original.get("id")).longValue());
        assertEquals("alice", original.get("name"));
        assertEquals(20, ((Number) original.get("age")).intValue());
        Map<?, ?> update = (Map<?, ?>) event.getContentJson().get("update");
        assertEquals(Collections.singleton("age"), update.keySet());
        assertEquals(21, ((Number) update.get("age")).intValue());
        assertEquals(1L, ((Number) event.getTargetKeyJson().get("id")).longValue());
    }

    @Test
    void updateWithNoColumnChangeRecordsNothing() {
        seed(1L, "alice", 20);
        useRule("t_user", null, null, null);

        mapper.update(1L, "alice", 20);
        session.commit();

        assertTrue(events.isEmpty());
    }

    @Test
    void parameterizedWhereSelectsOriginalByUnchangedColumn() {
        seed(1L, "alice", 20);
        seed(2L, "alice", 30);
        useRule("t_user", null, null, null);

        assertEquals(2, mapper.updateAgeByName("alice", 40));
        session.commit();

        assertEquals(2, events.size());
        Map<Long, AuditEvent> byId = new HashMap<Long, AuditEvent>();
        for (AuditEvent event : events) {
            Map<?, ?> original = (Map<?, ?>) event.getContentJson().get("original");
            byId.put(((Number) original.get("id")).longValue(), event);
        }
        assertEquals(20, ((Number) ((Map<?, ?>) byId.get(1L).getContentJson().get("original")).get("age")).intValue());
        assertEquals(40, ((Number) ((Map<?, ?>) byId.get(1L).getContentJson().get("update")).get("age")).intValue());
        assertEquals(2L, ((Number) ((Map<?, ?>) byId.get(2L).getContentJson().get("original")).get("id")).longValue());
    }

    @Test
    void deleteRecordsOriginalAndEmptyUpdate() {
        seed(1L, "alice", 20);
        useRule("t_user", null, null, null);

        assertEquals(1, mapper.delete(1L));
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> content = events.get(0).getContentJson();
        assertEquals("DELETE", content.get("operation"));
        assertEquals("alice", ((Map<?, ?>) content.get("original")).get("name"));
        assertTrue(((Map<?, ?>) content.get("update")).isEmpty());
        assertEquals(1L, ((Number) events.get(0).getTargetKeyJson().get("id")).longValue());
    }

    @Test
    void deleteWithInClauseBindsAllParameters() {
        seed(1L, "alice", 20);
        seed(2L, "bob", 30);
        useRule("t_user", null, null, null);

        assertEquals(2, mapper.deleteIn(1L, 2L));
        session.commit();

        assertEquals(2, events.size());
        Map<Long, String> names = new HashMap<Long, String>();
        for (AuditEvent event : events) {
            Map<?, ?> original = (Map<?, ?>) event.getContentJson().get("original");
            names.put(((Number) original.get("id")).longValue(), String.valueOf(original.get("name")));
        }
        assertEquals("alice", names.get(1L));
        assertEquals("bob", names.get(2L));
    }

    @Test
    void insertRecordsColumnsAndEmptyOriginal() {
        useRule("t_user", null, null, null);

        mapper.insert(9L, "bob", 18);
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> content = events.get(0).getContentJson();
        assertTrue(((Map<?, ?>) content.get("original")).isEmpty());
        assertEquals("bob", ((Map<?, ?>) content.get("update")).get("name"));
        assertEquals(18, ((Number) ((Map<?, ?>) content.get("update")).get("age")).intValue());
    }

    @Test
    void insertMapsValuesByColumnPositionWhenParamNamesDiffer() {
        useRule("t_user", null, null, null);

        mapper.insertNamed(7L, "王五", 19);
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals(7L, ((Number) update.get("id")).longValue());
        assertEquals("王五", update.get("name"));
        assertEquals(19, ((Number) update.get("age")).intValue());
    }

    @Test
    void multiRowInsertRecordsEveryRow() {
        useRule("t_user", null, null, null);
        List<Map<String, Object>> users = new ArrayList<Map<String, Object>>();
        Map<String, Object> first = new LinkedHashMap<String, Object>();
        first.put("id", 7L); first.put("name", "王五"); first.put("age", 19);
        users.add(first);
        Map<String, Object> second = new LinkedHashMap<String, Object>();
        second.put("id", 8L); second.put("name", "赵六"); second.put("age", 20);
        users.add(second);

        assertEquals(2, mapper.insertBatch(users));
        session.commit();

        assertEquals(2, events.size());
        Map<?, ?> update0 = (Map<?, ?>) events.get(0).getContentJson().get("update");
        Map<?, ?> update1 = (Map<?, ?>) events.get(1).getContentJson().get("update");
        assertEquals(7L, ((Number) update0.get("id")).longValue());
        assertEquals("王五", update0.get("name"));
        assertEquals(8L, ((Number) update1.get("id")).longValue());
        assertEquals("赵六", update1.get("name"));
    }

    @Test
    void generatedKeyFillsTargetKeyJson() {
        useRule("t_gen", null, null, "{\"targetKeys\":[\"id\"]}");
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        row.put("name", "gen");
        assertEquals(1, mapper.insertGenerated(row));
        session.commit();

        assertEquals(1, events.size());
        Object generated = row.get("id");
        assertNotNull(generated);
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals(((Number) generated).longValue(), ((Number) update.get("id")).longValue());
        assertEquals(((Number) generated).longValue(),
                ((Number) events.get(0).getTargetKeyJson().get("id")).longValue());
    }

    @Test
    void updateWithoutIdColumnFallsBackToWholeOriginalRow() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO t_log(code, msg) VALUES ('c1', 'old')");
        }
        useRule("t_log", null, null, null);

        mapper.updateLog("c1", "new");
        session.commit();

        assertFalse(metricNames.contains("audit.db.skipped"));
        assertEquals(1, events.size());
        Map<?, ?> original = (Map<?, ?>) events.get(0).getContentJson().get("original");
        assertEquals("c1", original.get("code"));
        assertEquals("old", original.get("msg"));
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals(Collections.singleton("msg"), update.keySet());
        assertEquals("new", update.get("msg"));
    }

    @Test
    void tableOutsideRulesIsIgnored() {
        seed(1L, "alice", 20);
        useRule("t_other", null, null, null);

        mapper.update(1L, "bob", 21);
        session.commit();

        assertTrue(events.isEmpty());
        assertEquals("bob", mapper.selectById(1L).get("name"));
    }

    @Test
    void updateMatchingNoRowRecordsNothing() {
        useRule("t_user", null, null, null);

        assertEquals(0, mapper.update(404L, "bob", 21));
        session.commit();

        assertTrue(events.isEmpty());
    }

    @Test
    void primaryKeyFromRuleIsUsedForPostUpdateLookup() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO t_uid(uid, id, name) VALUES (1, 999, 'alice')");
        }
        useRule("t_uid", null, null, "{\"primaryKey\":\"uid\"}");

        mapper.updateUid(1L, "bob");
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> original = (Map<?, ?>) events.get(0).getContentJson().get("original");
        assertEquals(1L, ((Number) original.get("uid")).longValue());
        assertEquals(999L, ((Number) original.get("id")).longValue());
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals("bob", update.get("name"));
        assertEquals(1L, ((Number) events.get(0).getTargetKeyJson().get("uid")).longValue());
    }

    @Test
    void specialPrimaryKeyColumnIsQuotedAndDoesNotFallBackToId() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO t_special (`user-id`, id, name) VALUES (1, 100, 'alice')");
            statement.execute("INSERT INTO t_special (`user-id`, id, name) VALUES (2, 1, 'wrong')");
        }
        useRule("t_special", null, null, "{\"primaryKey\":\"user-id\"}");

        assertEquals(1, mapper.updateSpecial(1L, "bob"));
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> original = (Map<?, ?>) events.get(0).getContentJson().get("original");
        assertEquals("alice", original.get("name"));
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals("bob", update.get("name"));
    }

    @Test
    void includeIgnoreAndMaxRowsKeepFirstRowAndEmitOverflow() {
        seed(1L, "alice", 20);
        seed(2L, "alice", 30);
        useRule("t_user", null, null,
                "{\"maxRows\":1,\"includeColumns\":[\"id\",\"name\",\"age\"],"
                        + "\"ignoreColumns\":[\"name\"],\"primaryKey\":\"id\",\"targetKeys\":[\"id\"]}");

        assertEquals(2, mapper.updateAgeByName("alice", 40));
        session.commit();

        assertEquals(2, events.size());
        AuditEvent rowEvent = events.get(0);
        assertEquals(1L, ((Number) ((Map<?, ?>) rowEvent.getContentJson().get("original")).get("id")).longValue());
        assertFalse(((Map<?, ?>) rowEvent.getContentJson().get("original")).containsKey("name"));
        assertFalse(((Map<?, ?>) rowEvent.getContentJson().get("update")).containsKey("name"));
        assertEquals(1L, ((Number) rowEvent.getTargetKeyJson().get("id")).longValue());

        AuditEvent overflow = events.get(1);
        assertEquals(Boolean.TRUE, overflow.getContentJson().get("truncated"));
        assertEquals(2, overflow.getContentJson().get("rowCount"));
        assertEquals(1, overflow.getContentJson().get("recordedRows"));
        assertTrue(overflow.getTargetKeyJson().isEmpty());
        assertTrue(metricNames.contains("audit.db.truncated"));
    }

    @Test
    void rowsAtMaxRowsBoundaryAreAllRecordedWithoutOverflow() {
        seed(1L, "alice", 20);
        seed(2L, "alice", 30);
        useRule("t_user", null, null, "{\"maxRows\":2}");

        assertEquals(2, mapper.updateAgeByName("alice", 40));
        session.commit();

        assertEquals(2, events.size());
        for (AuditEvent event : events) {
            assertFalse(event.getContentJson().containsKey("truncated"));
        }
    }

    @Test
    void nestedParamUpdateAndInsertResolveProperties() {
        seed(1L, "alice", 20);
        useRule("t_user", null, null, "{\"primaryKey\":\"id\",\"targetKeys\":[\"id\"]}");
        events.clear();

        UserForm update = new UserForm();
        update.setId(1L);
        update.setName("bob");
        update.setAge(21);
        assertEquals(1, mapper.updateNested(update));
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> updateContent = events.get(0).getContentJson();
        assertEquals(1L, ((Number) ((Map<?, ?>) updateContent.get("original")).get("id")).longValue());
        assertEquals("bob", ((Map<?, ?>) updateContent.get("update")).get("name"));
        assertEquals(1L, ((Number) events.get(0).getTargetKeyJson().get("id")).longValue());

        events.clear();
        UserForm insert = new UserForm();
        insert.setId(9L);
        insert.setName("carol");
        insert.setAge(18);
        assertEquals(1, mapper.insertNested(insert));
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> insertUpdate = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals(9L, ((Number) insertUpdate.get("id")).longValue());
        assertEquals("carol", insertUpdate.get("name"));
        assertEquals(18, ((Number) insertUpdate.get("age")).intValue());
        assertEquals(9L, ((Number) events.get(0).getTargetKeyJson().get("id")).longValue());
    }

    @Test
    void tableAliasIsPreservedForOriginalAndUpdatedQueries() {
        seed(1L, "alice", 20);
        useRule("t_user", null, null, "{\"primaryKey\":\"id\",\"targetKeys\":[\"id\"]}");

        assertEquals(1, mapper.updateWithAlias(1L, "bob"));
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> original = (Map<?, ?>) events.get(0).getContentJson().get("original");
        assertEquals("alice", original.get("name"));
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals("bob", update.get("name"));
        assertEquals(1L, ((Number) events.get(0).getTargetKeyJson().get("id")).longValue());
        assertFalse(metricNames.contains("audit.db.skipped"));
    }

    @Test
    void primaryKeyUpdateProducesEventWithNewTargetKey() {
        seed(1L, "alice", 20);
        useRule("t_user", "[\"UPDATE\"]", null, "{\"primaryKey\":\"id\",\"targetKeys\":[\"id\"]}");

        assertEquals(1, mapper.updateId(1L, 2L));
        session.commit();

        assertEquals(1, events.size());
        AuditEvent event = events.get(0);
        Map<?, ?> original = (Map<?, ?>) event.getContentJson().get("original");
        assertEquals(1L, ((Number) original.get("id")).longValue());
        Map<?, ?> update = (Map<?, ?>) event.getContentJson().get("update");
        assertEquals(2L, ((Number) update.get("id")).longValue());
        assertEquals(2L, ((Number) event.getTargetKeyJson().get("id")).longValue());
        assertEquals("alice", mapper.selectById(2L).get("name"));
    }

    @Test
    void updateOverflowRowCountUsesAffectedRowsWhenWhereColumnChanges() {
        seed(1L, "alice", 20);
        seed(2L, "alice", 30);
        seed(3L, "alice", 40);
        useRule("t_user", null, null, "{\"maxRows\":1}");

        assertEquals(3, mapper.updateByWhereName("alice", "bob", 50));
        session.commit();

        assertEquals(2, events.size());
        AuditEvent overflow = events.get(1);
        assertEquals(Boolean.TRUE, overflow.getContentJson().get("truncated"));
        assertEquals(3, overflow.getContentJson().get("rowCount"));
        assertEquals(1, overflow.getContentJson().get("recordedRows"));
    }

    @Test
    void deleteOverflowRowCountUsesAffectedRows() {
        seed(1L, "alice", 20);
        seed(2L, "bob", 30);
        seed(3L, "carol", 40);
        useRule("t_user", "[\"DELETE\"]", null, "{\"maxRows\":1}");

        assertEquals(3, mapper.deleteByAge(20));
        session.commit();

        assertEquals(2, events.size());
        AuditEvent overflow = events.get(1);
        assertEquals(Boolean.TRUE, overflow.getContentJson().get("truncated"));
        assertEquals(3, overflow.getContentJson().get("rowCount"));
        assertEquals(1, overflow.getContentJson().get("recordedRows"));
    }

    @Test
    void conditionFiltersRowEvents() {
        seed(1L, "alice", 20);
        useRule("t_user", "[\"UPDATE\"]", "#changed['age'] > 25", null);

        mapper.update(1L, "bob", 21);
        session.commit();
        assertTrue(events.isEmpty());

        mapper.update(1L, "carol", 30);
        session.commit();
        assertEquals(1, events.size());
        assertEquals("carol", ((Map<?, ?>) events.get(0).getContentJson().get("update")).get("name"));
    }

    @Test
    void comparatorSuppressesRandomCiphertextAndCompanionColumn() {
        seedPhone(1L, "alice", 20, "iv1|alice", "iv1");
        final List<String> observed = new ArrayList<String>();
        registry.registerAll(bindings("t_user", "phone_cipher", "phone_iv"), new DbValueComparator() {
            @Override public Set<String> compare(DbValueContext context) {
                observed.add(context.getTable() + "." + context.getColumn());
                String before = decrypt(context.getOriginalValue("phone_cipher"));
                String after = decrypt(context.getUpdatedValue("phone_cipher"));
                return before.equals(after)
                        ? Collections.<String>emptySet() : Collections.singleton("phone_cipher");
            }
        });
        useRule("t_user", null, null, null);

        mapper.updatePhone(1L, "iv2|alice", "iv2");
        session.commit();

        assertTrue(events.isEmpty());
        assertTrue(observed.contains("t_user.phone_cipher"));
        assertTrue(observed.contains("t_user.phone_iv"));
    }

    @Test
    void comparatorOnlyRecordsDecidedFieldsWhenPlaintextChanges() {
        seedPhone(1L, "alice", 20, "iv1|alice", "iv1");
        registry.registerAll(bindings("t_user", "phone_cipher", "phone_iv"), new DbValueComparator() {
            @Override public Set<String> compare(DbValueContext context) {
                String before = decrypt(context.getOriginalValue("phone_cipher"));
                String after = decrypt(context.getUpdatedValue("phone_cipher"));
                return before.equals(after)
                        ? Collections.<String>emptySet() : Collections.singleton("phone_cipher");
            }
        });
        useRule("t_user", null, null, null);

        mapper.updatePhone(1L, "iv2|bob", "iv2");
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals(Collections.singleton("phone_cipher"), update.keySet());
        assertEquals("iv2|bob", update.get("phone_cipher"));
        Map<?, ?> original = (Map<?, ?>) events.get(0).getContentJson().get("original");
        assertEquals("iv1|alice", original.get("phone_cipher"));
    }

    @Test
    void everyBoundColumnComparatorIsEvaluated() {
        seedPhone(1L, "alice", 20, "iv1|alice", "iv1");
        final List<String> calls = new ArrayList<String>();
        registry.register("t_user", "phone_cipher", new DbValueComparator() {
            @Override public Set<String> compare(DbValueContext context) {
                calls.add("phone_cipher");
                return new HashSet<String>(Arrays.asList("phone_cipher", "phone_iv"));
            }
        });
        registry.register("t_user", "phone_iv", new DbValueComparator() {
            @Override public Set<String> compare(DbValueContext context) {
                calls.add("phone_iv");
                return Collections.singleton("phone_iv");
            }
        });
        useRule("t_user", null, null, null);

        mapper.updatePhone(1L, "iv2|alice", "iv2");
        session.commit();

        assertEquals(1, events.size());
        assertTrue(calls.contains("phone_cipher"));
        assertTrue(calls.contains("phone_iv"));
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals(new HashSet<String>(Arrays.asList("phone_cipher", "phone_iv")), update.keySet());
        assertEquals("iv2|alice", update.get("phone_cipher"));
        assertEquals("iv2", update.get("phone_iv"));
    }

    @Test
    void comparatorFailureFallsBackToRecordingTheColumn() {
        seedPhone(1L, "alice", 20, "iv1|alice", "iv1");
        registry.register("t_user", "phone_iv", new DbValueComparator() {
            @Override public Set<String> compare(DbValueContext context) {
                throw new IllegalStateException("decrypt failed");
            }
        });
        useRule("t_user", null, null, null);

        mapper.updatePhone(1L, "iv2|alice", "iv2");
        session.commit();

        assertEquals(1, events.size());
        Map<?, ?> update = (Map<?, ?>) events.get(0).getContentJson().get("update");
        assertEquals("iv2", update.get("phone_iv"));
        assertEquals("iv2|alice", update.get("phone_cipher"));
    }

    @Test
    void unsafeSqlIsSkippedButBusinessStillRuns() {
        seed(1L, "alice", 20);
        useRule("t_user", null, null, null);

        assertEquals(1, mapper.updateWithSubquery());
        session.commit();

        assertTrue(events.isEmpty());
        assertTrue(metricNames.contains("audit.db.skipped"));
        assertEquals(21, ((Number) mapper.selectById(1L).get("age")).intValue());
    }

    @Test
    void batchExecutorIsSkipped() {
        seed(1L, "alice", 20);
        useRule("t_user", null, null, null);
        SqlSession batchSession = factory.openSession(org.apache.ibatis.session.ExecutorType.BATCH);
        try {
            TestMapper batchMapper = batchSession.getMapper(TestMapper.class);
            batchMapper.update(1L, "bob", 21);
            batchSession.flushStatements();
            batchSession.commit();
        } finally {
            batchSession.close();
        }
        assertTrue(events.isEmpty());
        assertTrue(metricNames.contains("audit.db.skipped"));
    }

    @Test
    void inactiveEngineDoesNotResolveBoundSql() throws Throwable {
        final AtomicInteger boundSqlCalls = new AtomicInteger();
        final Configuration configuration = new Configuration();
        org.apache.ibatis.mapping.SqlSource sqlSource = new org.apache.ibatis.mapping.SqlSource() {
            @Override public org.apache.ibatis.mapping.BoundSql getBoundSql(Object parameterObject) {
                boundSqlCalls.incrementAndGet();
                return new org.apache.ibatis.mapping.BoundSql(configuration,
                        "INSERT INTO t_user(id) VALUES (?)",
                        Collections.singletonList(new org.apache.ibatis.mapping.ParameterMapping.Builder(
                                configuration, "id", Long.class).build()), parameterObject);
            }
        };
        MappedStatement statement = new MappedStatement.Builder(configuration, "test.insert",
                sqlSource, org.apache.ibatis.mapping.SqlCommandType.INSERT).build();
        final AtomicInteger updates = new AtomicInteger();
        Executor executor = (Executor) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{Executor.class},
                (proxy, method, args) -> {
                    if ("update".equals(method.getName())) {
                        updates.incrementAndGet();
                        return 1;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        Invocation invocation = new Invocation(executor,
                Executor.class.getMethod("update", MappedStatement.class, Object.class),
                new Object[]{statement, new HashMap<String, Object>()});

        MybatisDbChangeInterceptor interceptor = new MybatisDbChangeInterceptor(registry, engine);
        assertEquals(1, interceptor.intercept(invocation));
        assertEquals(1, updates.get());
        assertEquals(0, boundSqlCalls.get());
    }

    @Test
    void failedStatementIsNotExecutedTwice() throws Exception {
        seed(1L, "alice", 20);
        useRule("t_user", null, null, null);
        final AtomicInteger calls = new AtomicInteger();
        final Connection connection = DriverManager.getConnection(URL, "sa", "");
        final org.apache.ibatis.transaction.Transaction transaction =
                (org.apache.ibatis.transaction.Transaction) java.lang.reflect.Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{org.apache.ibatis.transaction.Transaction.class},
                        (proxy, method, args) -> {
                            if ("getConnection".equals(method.getName())) {
                                return connection;
                            }
                            return null;
                        });
        final Executor executor = (Executor) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[]{Executor.class},
                (proxy, method, args) -> {
                    if ("update".equals(method.getName())) {
                        calls.incrementAndGet();
                        throw new IllegalStateException("business failure");
                    }
                    if ("getTransaction".equals(method.getName())) {
                        return transaction;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        MappedStatement statement = factory.getConfiguration()
                .getMappedStatement(TestMapper.class.getName() + ".update");
        Map<String, Object> parameter = new HashMap<String, Object>();
        parameter.put("id", 1L);
        parameter.put("name", "bob");
        parameter.put("age", 21);
        Invocation invocation = new Invocation(executor,
                Executor.class.getMethod("update", MappedStatement.class, Object.class),
                new Object[]{statement, parameter});
        MybatisDbChangeInterceptor interceptor = new MybatisDbChangeInterceptor(registry, engine);
        assertThrows(Throwable.class, () -> interceptor.intercept(invocation));
        assertEquals(1, calls.get());
        assertTrue(events.isEmpty());
        connection.close();
    }

    @Test
    void preQueryFailureDoesNotBlockBusiness() throws Throwable {
        useRule("t_user", null, null, null);
        final AtomicInteger updates = new AtomicInteger();
        final Connection connection = (Connection) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("prepareStatement".equals(method.getName())) {
                        throw new java.sql.SQLException("pre-query down");
                    }
                    return null;
                });
        final org.apache.ibatis.transaction.Transaction transaction =
                (org.apache.ibatis.transaction.Transaction) java.lang.reflect.Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{org.apache.ibatis.transaction.Transaction.class},
                        (proxy, method, args) -> {
                            if ("getConnection".equals(method.getName())) {
                                return connection;
                            }
                            return null;
                        });
        final Executor executor = (Executor) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{Executor.class},
                (proxy, method, args) -> {
                    if ("update".equals(method.getName())) {
                        updates.incrementAndGet();
                        return 1;
                    }
                    if ("getTransaction".equals(method.getName())) {
                        return transaction;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        MappedStatement statement = factory.getConfiguration()
                .getMappedStatement(TestMapper.class.getName() + ".update");
        Map<String, Object> parameter = new HashMap<String, Object>();
        parameter.put("id", 1L);
        parameter.put("name", "bob");
        parameter.put("age", 21);
        Invocation invocation = new Invocation(executor,
                Executor.class.getMethod("update", MappedStatement.class, Object.class),
                new Object[]{statement, parameter});
        Object result = new MybatisDbChangeInterceptor(registry, engine).intercept(invocation);
        assertEquals(1, result);
        assertEquals(1, updates.get());
        assertTrue(events.isEmpty());
        assertTrue(metricNames.contains("audit.db.skipped"));
    }

    private void seedPhone(long id, String name, int age, String cipher, String iv) {
        mapper.insertPhone(id, name, age, cipher, iv);
        session.commit();
    }

    private static String decrypt(Object cipher) {
        String value = String.valueOf(cipher);
        int index = value.indexOf('|');
        return index < 0 ? value : value.substring(index + 1);
    }

    private static Map<String, Set<String>> bindings(String table, String... columns) {
        Map<String, Set<String>> bindings = new LinkedHashMap<String, Set<String>>();
        bindings.put(table, new HashSet<String>(Arrays.asList(columns)));
        return bindings;
    }
}
