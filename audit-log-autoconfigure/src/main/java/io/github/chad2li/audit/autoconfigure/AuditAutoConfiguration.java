package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.config.annotation.AnnotationAuditConfigSource;
import io.github.chad2li.audit.config.db.JdbcAuditConfigSource;
import io.github.chad2li.audit.core.aop.AuditAdvisorFactory;
import io.github.chad2li.audit.core.aop.AuditMethodInterceptor;
import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.AsyncAuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeadLetterHandler;
import io.github.chad2li.audit.core.dispatch.DirectAuditDispatcher;
import io.github.chad2li.audit.core.engine.AuditEngine;
import io.github.chad2li.audit.core.engine.CollectEngine;
import io.github.chad2li.audit.core.engine.RenderEngine;
import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.model.AuditEvent;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.spel.AuditFunctionRegistry;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditCleaner;
import io.github.chad2li.audit.core.spi.AuditCollector;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditFailureHandler;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.core.spi.DbChangeSource;
import io.github.chad2li.audit.core.spi.DbColumnComparator;
import io.github.chad2li.audit.core.spi.DbValueComparator;
import io.github.chad2li.audit.core.spi.DbValueComparatorRegistry;
import io.github.chad2li.audit.intercept.mybatis.MybatisDbChangeInterceptor;
import io.github.chad2li.audit.intercept.mybatis.MybatisDbChangeSource;
import io.github.chad2li.audit.storage.db.JdbcAuditCleaner;
import io.github.chad2li.audit.storage.db.JdbcAuditStore;
import io.github.chad2li.audit.storage.es.EsAuditCleaner;
import io.github.chad2li.audit.storage.es.EsAuditClient;
import io.github.chad2li.audit.storage.es.EsAuditProperties;
import io.github.chad2li.audit.storage.es.EsAuditStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.Advisor;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Configuration
@EnableAspectJAutoProxy(proxyTargetClass = true)
@EnableConfigurationProperties({AuditProperties.class, EsAuditProperties.class})
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditAutoConfiguration {
    private static final Logger log = LoggerFactory.getLogger(AuditAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public AnnotationAuditConfigSource annotationAuditConfigSource() {
        return new AnnotationAuditConfigSource();
    }

    @Bean
    public static BeanPostProcessor auditAnnotationRegistrar(AuditProperties properties,
                                                             AnnotationAuditConfigSource source) {
        return new AuditAnnotationRegistrar(properties, source);
    }

    @Bean
    @ConditionalOnProperty(prefix = "audit.config", name = "db-enabled", havingValue = "true")
    public AuditConfigSource jdbcAuditConfigSource(JdbcTemplate jdbc) {
        return new JdbcAuditConfigSource(jdbc);
    }

    @Bean
    @ConditionalOnMissingBean
    public DbValueComparatorRegistry dbValueComparatorRegistry() {
        return new DbValueComparatorRegistry();
    }

    /**
     * 收集所有 DbColumnComparator Bean，在单例初始化完成后一次性注册。
     * 运行期只查注册表缓存，不逐次调用 supports 判断。
     */
    @Bean
    public SmartInitializingSingleton auditDbValueComparatorRegistrar(
            final DbValueComparatorRegistry registry,
            final ObjectProvider<DbColumnComparator> columnComparators,
            final ObjectProvider<DbValueComparator> allComparators) {
        return new SmartInitializingSingleton() {
            @Override public void afterSingletonsInstantiated() {
                for (DbColumnComparator comparator : columnComparators) {
                    Map<String, Set<String>> bindings = comparator.bindings();
                    if (bindings == null || bindings.isEmpty()) {
                        log.warn("DbColumnComparator {} declares no bindings, not registered",
                                comparator.getClass().getName());
                        continue;
                    }
                    registry.registerAll(bindings, comparator);
                }
                for (DbValueComparator comparator : allComparators) {
                    if (!(comparator instanceof DbColumnComparator)) {
                        log.warn("DbValueComparator {} has no bindings and is not auto-registered; "
                                + "implement DbColumnComparator or register it manually",
                                comparator.getClass().getName());
                    }
                }
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public SnapshotManager auditSnapshotManager(List<AuditConfigSource> sources) {
        return new SnapshotManager(sources);
    }

    @Bean
    public SmartInitializingSingleton auditSnapshotBootstrap(final SnapshotManager snapshots) {
        return new SmartInitializingSingleton() {
            @Override public void afterSingletonsInstantiated() {
                snapshots.refresh();
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditContextProvider auditContextProvider() {
        return new AuditContextProvider() {
            @Override public AuditSubject current() { return new AuditSubject(); }
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditFailureHandler auditFailureHandler(AuditProperties properties) {
        String path = properties.getDeadLetter().getPath();
        if (path == null || path.trim().isEmpty()) {
            path = "audit-dead-letter.log";
        }
        return new DeadLetterHandler(new File(path));
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditStore auditStore(ObjectProvider<EsAuditClient> esClient,
                                 ObjectProvider<JdbcTemplate> jdbcTemplate,
                                 EsAuditProperties esProperties) {
        EsAuditClient es = esClient.getIfAvailable();
        if (es != null) {
            return new EsAuditStore(es, esProperties);
        }
        JdbcTemplate jdbc = jdbcTemplate.getIfAvailable();
        if (jdbc != null) {
            return new JdbcAuditStore(jdbc);
        }
        return new AuditStore() {
            @Override public void write(List<AuditEvent> events) {
                log.warn("no JdbcTemplate or EsAuditClient available, dropped {} audit events",
                        events == null ? 0 : events.size());
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditCleaner auditCleaner(ObjectProvider<EsAuditClient> esClient,
                                     ObjectProvider<JdbcTemplate> jdbcTemplate,
                                     AuditProperties properties,
                                     EsAuditProperties esProperties) {
        EsAuditClient es = esClient.getIfAvailable();
        if (es != null) {
            return new EsAuditCleaner(es, esProperties, properties.getRetention().getDays());
        }
        JdbcTemplate jdbc = jdbcTemplate.getIfAvailable();
        return jdbc == null ? null : new JdbcAuditCleaner(jdbc, properties.getRetention().getDays());
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditDispatcher auditDispatcher(AuditStore store, AuditFailureHandler failureHandler,
                                           AuditProperties properties) {
        if (!properties.isAsync()) {
            return new DirectAuditDispatcher(store);
        }
        return new AsyncAuditDispatcher(properties.getQueueCapacity(), properties.getBatchSize(),
                store, failureHandler, properties.getOverflowPolicy());
    }

    @Bean
    public DisposableBean auditDispatcherShutdown(final AuditDispatcher dispatcher, final AuditProperties properties) {
        return new DisposableBean() {
            @Override public void destroy() {
                dispatcher.shutdown(properties.getShutdownTimeoutMillis());
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean
    public SpelSandbox spelSandbox(ObjectProvider<AuditFunctionRegistry> functions) {
        return new SpelSandbox(functions.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditEngine auditEngine(SnapshotManager snapshots, AuditContextProvider contextProvider,
                                   ObjectProvider<DbChangeSource> dbChangeSource,
                                   ObjectProvider<AuditMetrics> metrics, SpelSandbox sandbox,
                                   List<AuditCollector> collectors, AuditDispatcher dispatcher,
                                   AuditProperties properties) {
        return new AuditEngine(snapshots, new RuleMatcher(), sandbox,
                new CollectEngine(sandbox, collectors), new RenderEngine(sandbox),
                contextProvider, dbChangeSource.getIfAvailable(), dispatcher,
                properties.getDeliveryPolicy(), metrics.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public Advisor auditAdvisor(AuditEngine engine, AuditProperties properties) {
        String basePackages = properties.getBasePackages();
        if (basePackages == null || basePackages.trim().isEmpty()) {
            log.warn("audit.base-packages is empty, audit AOP disabled");
            return null;
        }
        return AuditAdvisorFactory.create(basePackages, new AuditMethodInterceptor(engine));
    }

    @Configuration
    @ConditionalOnClass(name = "org.apache.ibatis.plugin.Interceptor")
    static class MybatisConfiguration {
        @Bean
        @ConditionalOnMissingBean
        public MybatisDbChangeInterceptor mybatisDbChangeInterceptor(
                DbValueComparatorRegistry comparatorRegistry) {
            return new MybatisDbChangeInterceptor(comparatorRegistry);
        }

        @Bean
        @ConditionalOnMissingBean(DbChangeSource.class)
        public DbChangeSource mybatisDbChangeSource() {
            return new MybatisDbChangeSource();
        }
    }
}
