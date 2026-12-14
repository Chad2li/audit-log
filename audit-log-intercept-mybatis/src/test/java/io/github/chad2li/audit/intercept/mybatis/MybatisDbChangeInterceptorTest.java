package io.github.chad2li.audit.intercept.mybatis;

import io.github.chad2li.audit.core.spi.DbChanges;
import io.github.chad2li.audit.core.spi.DbLogTableConfig;
import io.github.chad2li.audit.core.spi.DbValueComparator;
import io.github.chad2li.audit.core.spi.DbValueComparatorRegistry;
import io.github.chad2li.audit.core.spi.DbValueContext;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.session.Configuration;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MybatisDbChangeInterceptorTest {
    private static final String URL = "jdbc:h2:mem:audit_mybatis;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";

    private SqlSessionFactory factory;
    private SqlSession session;
    private TestMapper mapper;
    private DbValueComparatorRegistry registry;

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

        @Update("UPDATE t_user SET name = #{name}, age = #{age} WHERE id = #{id}")
        int update(@Param("id") Long id, @Param("name") String name, @Param("age") Integer age);

        @Update("UPDATE t_user SET age = #{age} WHERE name = #{name}")
        int updateAgeByName(@Param("name") String name, @Param("age") Integer age);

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

        @Select("SELECT * FROM t_user WHERE id = #{id}")
        Map<String, Object> selectById(@Param("id") Long id);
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
            statement.execute("CREATE TABLE t_user (id BIGINT PRIMARY KEY, name VARCHAR(64), age INT, "
                    + "phone_cipher VARCHAR(128), phone_iv VARCHAR(64))");
            statement.execute("CREATE TABLE t_log (code VARCHAR(64) PRIMARY KEY, msg VARCHAR(64))");
            statement.execute("CREATE TABLE t_uid (uid BIGINT PRIMARY KEY, id BIGINT, name VARCHAR(64))");
            statement.execute("CREATE TABLE t_special (`user-id` BIGINT PRIMARY KEY, id BIGINT, name VARCHAR(64))");
        }
        UnpooledDataSource dataSource = new UnpooledDataSource("org.h2.Driver", URL, "sa", "");
        Environment environment = new Environment("test", new JdbcTransactionFactory(), dataSource);
        Configuration configuration = new Configuration(environment);
        configuration.addMapper(TestMapper.class);
        registry = new DbValueComparatorRegistry();
        configuration.addInterceptor(new MybatisDbChangeInterceptor(registry));
        factory = new SqlSessionFactoryBuilder().build(configuration);
        session = factory.openSession();
        mapper = session.getMapper(TestMapper.class);
    }

    @AfterEach
    void tearDown() {
        DbChangeScope.clear();
        session.close();
    }

    private void seed(long id, String name, int age) {
        mapper.insert(id, name, age);
        session.commit();
    }

    @Test
    void updateRecordsFullOriginalAndOnlyChangedColumns() {
        seed(1L, "alice", 20);
        DbChangeScope.begin(Collections.singleton("t_user"));

        assertEquals(1, mapper.update(1L, "alice", 21));
        session.commit();

        DbChanges changes = DbChangeScope.drain();
        List<DbChanges.RowDiff> rows = changes.getTables().get("t_user");
        assertEquals(1, rows.size());
        Map<String, Object> original = rows.get(0).getOriginal();
        assertEquals(1L, ((Number) original.get("id")).longValue());
        assertEquals("alice", original.get("name"));
        assertEquals(20, ((Number) original.get("age")).intValue());
        Map<String, Object> update = rows.get(0).getUpdate();
        assertEquals(Collections.singleton("age"), update.keySet());
        assertEquals(21, ((Number) update.get("age")).intValue());
    }

    @Test
    void updateWithNoColumnChangeRecordsNothing() {
        seed(1L, "alice", 20);
        DbChangeScope.begin(Collections.singleton("t_user"));

        mapper.update(1L, "alice", 20);
        session.commit();

        assertTrue(DbChangeScope.drain().getTables().isEmpty());
    }

    @Test
    void parameterizedWhereSelectsOriginalByUnchangedColumn() {
        seed(1L, "alice", 20);
        seed(2L, "alice", 30);
        DbChangeScope.begin(Collections.singleton("t_user"));

        assertEquals(2, mapper.updateAgeByName("alice", 40));
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_user");
        assertEquals(2, rows.size());
        assertEquals(1L, ((Number) rows.get(0).getOriginal().get("id")).longValue());
        assertEquals(20, ((Number) rows.get(0).getOriginal().get("age")).intValue());
        assertEquals(40, ((Number) rows.get(0).getUpdate().get("age")).intValue());
        assertEquals(2L, ((Number) rows.get(1).getOriginal().get("id")).longValue());
    }

    @Test
    void deleteRecordsOriginalAndEmptyUpdate() {
        seed(1L, "alice", 20);
        DbChangeScope.begin(Collections.singleton("t_user"));

        assertEquals(1, mapper.delete(1L));
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_user");
        assertEquals(1, rows.size());
        assertEquals("alice", rows.get(0).getOriginal().get("name"));
        assertTrue(rows.get(0).getUpdate().isEmpty());
    }

    @Test
    void deleteWithInClauseBindsAllParameters() {
        seed(1L, "alice", 20);
        seed(2L, "bob", 30);
        DbChangeScope.begin(Collections.singleton("t_user"));

        assertEquals(2, mapper.deleteIn(1L, 2L));
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_user");
        assertEquals(2, rows.size());
        assertEquals("alice", rows.get(0).getOriginal().get("name"));
        assertEquals("bob", rows.get(1).getOriginal().get("name"));
    }

    @Test
    void dbChangeSourceBridgesScope() {
        seed(1L, "alice", 20);
        MybatisDbChangeSource source = new MybatisDbChangeSource();
        source.begin(null, Collections.singleton("t_user"));

        mapper.update(1L, "bob", 20);
        session.commit();

        DbChanges changes = source.drain(null);
        assertEquals(1, changes.getTables().get("t_user").size());
    }

    @Test
    void failedStatementIsNotExecutedTwice() throws Exception {
        seed(1L, "alice", 20);
        DbChangeScope.begin(Collections.singleton("t_user"));

        final java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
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
        java.util.Map<String, Object> parameter = new java.util.HashMap<String, Object>();
        parameter.put("id", 1L);
        parameter.put("name", "bob");
        parameter.put("age", 21);
        Invocation invocation = new Invocation(executor,
                Executor.class.getMethod("update", MappedStatement.class, Object.class),
                new Object[]{statement, parameter});

        assertThrows(Throwable.class, () -> new MybatisDbChangeInterceptor().intercept(invocation));
        assertEquals(1, calls.get());
        connection.close();
    }

    @Test
    void noActiveScopeResolvesNoBoundSql() throws Throwable {
        final java.util.concurrent.atomic.AtomicInteger boundSqlCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final Configuration configuration = new Configuration();
        org.apache.ibatis.mapping.SqlSource sqlSource = new org.apache.ibatis.mapping.SqlSource() {
            @Override
            public org.apache.ibatis.mapping.BoundSql getBoundSql(Object parameterObject) {
                boundSqlCalls.incrementAndGet();
                return new org.apache.ibatis.mapping.BoundSql(configuration, "INSERT INTO t_user(id) VALUES (?)",
                        Collections.singletonList(
                                new org.apache.ibatis.mapping.ParameterMapping.Builder(
                                        configuration, "id", Long.class).build()),
                        parameterObject);
            }
        };
        MappedStatement statement = new MappedStatement.Builder(configuration, "test.insert",
                sqlSource, org.apache.ibatis.mapping.SqlCommandType.INSERT).build();
        final java.util.concurrent.atomic.AtomicInteger updates =
                new java.util.concurrent.atomic.AtomicInteger();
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
                new Object[]{statement, new java.util.HashMap<String, Object>()});

        assertEquals(1, new MybatisDbChangeInterceptor().intercept(invocation));
        assertEquals(1, updates.get());
        assertEquals(0, boundSqlCalls.get(),
                "without an active scope no dbDiff can be recorded, so the statement must not be parsed");
    }

    @Test
    void batchExecutorIsReportedAsSkippedInsteadOfSilentEmptyDiff() {
        seed(1L, "alice", 20);
        SqlSession batchSession = factory.openSession(org.apache.ibatis.session.ExecutorType.BATCH);
        try {
            TestMapper batchMapper = batchSession.getMapper(TestMapper.class);
            DbChangeScope.begin(Collections.singleton("t_user"));
            batchMapper.update(1L, "bob", 21);
            batchSession.flushStatements();
            batchSession.commit();

            DbChanges changes = DbChangeScope.drain();
            assertTrue(changes.getTables().isEmpty());
            assertTrue(changes.getSkipped().containsKey("t_user"));
        } finally {
            batchSession.close();
        }
    }

    @Test
    void multiRowInsertRecordsEveryRow() {
        DbChangeScope.begin(Collections.singleton("t_user"));
        List<Map<String, Object>> users = new ArrayList<Map<String, Object>>();
        Map<String, Object> first = new LinkedHashMap<String, Object>();
        first.put("id", 7L);
        first.put("name", "王五");
        first.put("age", 19);
        users.add(first);
        Map<String, Object> second = new LinkedHashMap<String, Object>();
        second.put("id", 8L);
        second.put("name", "赵六");
        second.put("age", 20);
        users.add(second);

        assertEquals(2, mapper.insertBatch(users));
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_user");
        assertEquals(2, rows.size());
        assertEquals(7L, ((Number) rows.get(0).getUpdate().get("id")).longValue());
        assertEquals("王五", rows.get(0).getUpdate().get("name"));
        assertEquals(19, ((Number) rows.get(0).getUpdate().get("age")).intValue());
        assertEquals(8L, ((Number) rows.get(1).getUpdate().get("id")).longValue());
        assertEquals("赵六", rows.get(1).getUpdate().get("name"));
        assertEquals(20, ((Number) rows.get(1).getUpdate().get("age")).intValue());
    }

    @Test
    void batchExecutorBehindAnotherPluginProxyIsStillDetected() throws Throwable {
        seed(1L, "alice", 20);
        DbChangeScope.begin(Collections.singleton("t_user"));
        final Executor batchExecutor = new org.apache.ibatis.executor.BatchExecutor(
                factory.getConfiguration(),
                new org.apache.ibatis.transaction.jdbc.JdbcTransaction(
                        DriverManager.getConnection(URL, "sa", "")));
        Executor proxy = (Executor) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{Executor.class},
                new TargetHoldingHandler(batchExecutor));

        MappedStatement statement = factory.getConfiguration()
                .getMappedStatement(TestMapper.class.getName() + ".update");
        Map<String, Object> parameter = new LinkedHashMap<String, Object>();
        parameter.put("id", 1L);
        parameter.put("name", "bob");
        parameter.put("age", 21);
        Invocation invocation = new Invocation(proxy,
                Executor.class.getMethod("update", MappedStatement.class, Object.class),
                new Object[]{statement, parameter});

        new MybatisDbChangeInterceptor().intercept(invocation);

        Map<String, String> skipped = DbChangeScope.drain().getSkipped();
        assertTrue(skipped.containsKey("t_user"));
        assertTrue(skipped.get("t_user").contains("batch"), skipped.get("t_user"));
    }

    /** 模拟 MyBatis Plugin：JDK 代理 + 持有真实 target 字段的 InvocationHandler。 */
    private static final class TargetHoldingHandler implements java.lang.reflect.InvocationHandler {
        private final Object target;

        private TargetHoldingHandler(Object target) {
            this.target = target;
        }

        @Override public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
            if ("update".equals(method.getName())) {
                return 1;
            }
            throw new UnsupportedOperationException(method.getName());
        }
    }

    @Test
    void insertMapsValuesByColumnPositionWhenParamNamesDiffer() {
        DbChangeScope.begin(Collections.singleton("t_user"));

        mapper.insertNamed(7L, "王五", 19);
        session.commit();

        DbChanges changes = DbChangeScope.drain();
        List<DbChanges.RowDiff> rows = changes.getTables().get("t_user");
        assertEquals(1, rows.size());
        assertEquals(7L, ((Number) rows.get(0).getUpdate().get("id")).longValue());
        assertEquals("王五", rows.get(0).getUpdate().get("name"));
        assertEquals(19, ((Number) rows.get(0).getUpdate().get("age")).intValue());
    }

    @Test
    void insertRecordsColumnsAndEmptyOriginal() {
        DbChangeScope.begin(Collections.singleton("t_user"));

        mapper.insert(9L, "bob", 18);
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_user");
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).getOriginal().isEmpty());
        assertEquals("bob", rows.get(0).getUpdate().get("name"));
        assertEquals(18, ((Number) rows.get(0).getUpdate().get("age")).intValue());
    }

    @Test
    void updateWithoutIdColumnFallsBackToWholeOriginalRow() {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO t_log(code, msg) VALUES ('c1', 'old')");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        DbChangeScope.begin(Collections.singleton("t_log"));

        mapper.updateLog("c1", "new");
        session.commit();

        DbChanges changes = DbChangeScope.drain();
        assertTrue(changes.getSkipped().isEmpty());
        List<DbChanges.RowDiff> rows = changes.getTables().get("t_log");
        assertEquals(1, rows.size());
        assertEquals("c1", rows.get(0).getOriginal().get("code"));
        assertEquals("old", rows.get(0).getOriginal().get("msg"));
        assertEquals(Collections.singleton("msg"), rows.get(0).getUpdate().keySet());
        assertEquals("new", rows.get(0).getUpdate().get("msg"));
    }

    @Test
    void tableOutsideScopeIsIgnored() {
        seed(1L, "alice", 20);
        DbChangeScope.begin(new HashSet<String>(Arrays.asList("other_table")));

        mapper.update(1L, "bob", 21);
        session.commit();

        assertTrue(DbChangeScope.drain().getTables().isEmpty());
        assertEquals("bob", mapper.selectById(1L).get("name"));
    }

    @Test
    void updateMatchingNoRowRecordsNothing() {
        DbChangeScope.begin(Collections.singleton("t_user"));

        assertEquals(0, mapper.update(404L, "bob", 21));
        session.commit();

        DbChanges changes = DbChangeScope.drain();
        assertTrue(changes.isEmpty());
        assertFalse(changes.getTables().containsKey("t_user"));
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
        DbChangeScope.begin(Collections.singleton("t_user"));

        mapper.updatePhone(1L, "iv2|alice", "iv2");
        session.commit();

        assertTrue(DbChangeScope.drain().getTables().isEmpty());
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
        DbChangeScope.begin(Collections.singleton("t_user"));

        mapper.updatePhone(1L, "iv2|bob", "iv2");
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_user");
        assertEquals(1, rows.size());
        assertEquals(Collections.singleton("phone_cipher"), rows.get(0).getUpdate().keySet());
        assertEquals("iv2|bob", rows.get(0).getUpdate().get("phone_cipher"));
        assertEquals("iv1|alice", rows.get(0).getOriginal().get("phone_cipher"));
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
        DbChangeScope.begin(Collections.singleton("t_user"));

        mapper.updatePhone(1L, "iv2|alice", "iv2");
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_user");
        assertEquals(1, rows.size());
        assertTrue(calls.contains("phone_cipher"));
        assertTrue(calls.contains("phone_iv"));
        assertEquals(new HashSet<String>(Arrays.asList("phone_cipher", "phone_iv")),
                rows.get(0).getUpdate().keySet());
        assertEquals("iv2|alice", rows.get(0).getUpdate().get("phone_cipher"));
        assertEquals("iv2", rows.get(0).getUpdate().get("phone_iv"));
    }

    @Test
    void comparatorFailureFallsBackToRecordingTheColumn() {
        seedPhone(1L, "alice", 20, "iv1|alice", "iv1");
        registry.register("t_user", "phone_iv", new DbValueComparator() {
            @Override public Set<String> compare(DbValueContext context) {
                throw new IllegalStateException("decrypt failed");
            }
        });
        DbChangeScope.begin(Collections.singleton("t_user"));

        mapper.updatePhone(1L, "iv2|alice", "iv2");
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_user");
        assertEquals(1, rows.size());
        assertEquals("iv2", rows.get(0).getUpdate().get("phone_iv"));
        assertEquals("iv2|alice", rows.get(0).getUpdate().get("phone_cipher"));
    }

    @Test
    void primaryKeyFromTableConfigIsUsedForPostUpdateLookup() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO t_uid(uid, id, name) VALUES (1, 999, 'alice')");
        }
        Map<String, DbLogTableConfig> configs = new LinkedHashMap<String, DbLogTableConfig>();
        configs.put("t_uid", new DbLogTableConfig("uid", 100));
        DbChangeScope.begin(configs);

        mapper.updateUid(1L, "bob");
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_uid");
        assertEquals(1, rows.size());
        assertEquals(1L, ((Number) rows.get(0).getOriginal().get("uid")).longValue());
        assertEquals(999L, ((Number) rows.get(0).getOriginal().get("id")).longValue());
        assertEquals("bob", rows.get(0).getUpdate().get("name"));
    }

    @Test
    void maxRowsFromTableConfigMarksTableTruncated() {
        seed(1L, "alice", 20);
        seed(2L, "alice", 30);
        Map<String, DbLogTableConfig> configs = new LinkedHashMap<String, DbLogTableConfig>();
        configs.put("t_user", new DbLogTableConfig("id", 1));
        DbChangeScope.begin(configs);

        assertEquals(2, mapper.updateAgeByName("alice", 40));
        session.commit();

        DbChanges changes = DbChangeScope.drain();
        assertEquals(Integer.valueOf(2), changes.getTruncated().get("t_user"));
        assertTrue(changes.getTables().get("t_user") == null
                || changes.getTables().get("t_user").isEmpty());
    }

    @Test
    void rowsAtMaxRowsBoundaryAreStillRecorded() {
        seed(1L, "alice", 20);
        seed(2L, "alice", 30);
        Map<String, DbLogTableConfig> configs = new LinkedHashMap<String, DbLogTableConfig>();
        configs.put("t_user", new DbLogTableConfig("id", 2));
        DbChangeScope.begin(configs);

        assertEquals(2, mapper.updateAgeByName("alice", 40));
        session.commit();

        DbChanges changes = DbChangeScope.drain();
        assertTrue(changes.getTruncated().isEmpty());
        assertEquals(2, changes.getTables().get("t_user").size());
    }

    @Test
    void specialPrimaryKeyColumnIsQuotedAndDoesNotFallBackToId() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
             Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO t_special (`user-id`, id, name) VALUES (1, 100, 'alice')");
            statement.execute("INSERT INTO t_special (`user-id`, id, name) VALUES (2, 1, 'wrong')");
        }
        Map<String, DbLogTableConfig> configs = new LinkedHashMap<String, DbLogTableConfig>();
        configs.put("t_special", new DbLogTableConfig("user-id", 100));
        DbChangeScope.begin(configs);

        assertEquals(1, mapper.updateSpecial(1L, "bob"));
        session.commit();

        List<DbChanges.RowDiff> rows = DbChangeScope.drain().getTables().get("t_special");
        assertEquals(1, rows.size());
        assertEquals("alice", rows.get(0).getOriginal().get("name"));
        assertEquals("bob", rows.get(0).getUpdate().get("name"));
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
