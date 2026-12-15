package io.github.chad2li.audit.autoconfigure;

import io.github.chad2li.audit.core.dispatch.AuditDispatcher;
import io.github.chad2li.audit.core.dispatch.AsyncAuditDispatcher;
import io.github.chad2li.audit.core.dispatch.DeadLetterHandler;
import io.github.chad2li.audit.core.dispatch.DirectAuditDispatcher;
import io.github.chad2li.audit.core.dispatch.SingleThreadAuditExecutor;
import io.github.chad2li.audit.core.engine.AuditEngine;
import io.github.chad2li.audit.core.engine.AuditEventPublisher;
import io.github.chad2li.audit.core.engine.CollectEngine;
import io.github.chad2li.audit.core.engine.RenderEngine;
import io.github.chad2li.audit.core.engine.TableAuditEngine;
import io.github.chad2li.audit.core.match.DbRuleMatcher;
import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.snapshot.SnapshotManager;
import io.github.chad2li.audit.core.snapshot.SnapshotRefresher;
import io.github.chad2li.audit.core.spel.AuditFunctionRegistry;
import io.github.chad2li.audit.core.spel.SpelSandbox;
import io.github.chad2li.audit.core.spi.AuditCollector;
import io.github.chad2li.audit.core.spi.AuditConfigSource;
import io.github.chad2li.audit.core.spi.AuditContextProvider;
import io.github.chad2li.audit.core.spi.AuditExecutor;
import io.github.chad2li.audit.core.spi.AuditFailureHandler;
import io.github.chad2li.audit.core.spi.AuditMetrics;
import io.github.chad2li.audit.core.spi.AuditStore;
import io.github.chad2li.audit.core.spi.DbColumnComparator;
import io.github.chad2li.audit.core.spi.DbValueComparator;
import io.github.chad2li.audit.core.spi.DbValueComparatorRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * 审计核心装配：配置快照、上下文、投递、SpEL 沙箱与引擎。
 */
@AutoConfiguration
@EnableConfigurationProperties(AuditProperties.class)
@ConditionalOnProperty(prefix = "audit", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditCoreAutoConfiguration {
    private static final Logger log = LoggerFactory.getLogger(AuditCoreAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public DbValueComparatorRegistry dbValueComparatorRegistry(AuditProperties properties) {
        return new DbValueComparatorRegistry(properties.getCache().getDbComparators());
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
    public SnapshotManager auditSnapshotManager(List<AuditConfigSource> sources,
                                                AuditProperties properties) {
        return new SnapshotManager(sources, properties.getCache().getTenantViews());
    }


    @Bean
    @ConditionalOnMissingBean
    public SnapshotRefresher auditSnapshotRefresher(SnapshotManager snapshots,
                                                    List<AuditConfigSource> sources,
                                                    ObjectProvider<AuditMetrics> metrics) {
        return new SnapshotRefresher(snapshots, sources, metrics.getIfAvailable());
    }

    /**
     * 快照周期刷新触发器：interval > 0 时按固定延迟调用 {@link SnapshotRefresher#refresh()}，
     * 单飞与异常隔离由 SnapshotRefresher 负责；0 表示不启动后台刷新。
     */
    @Bean
    public AuditSnapshotRefreshScheduler auditSnapshotRefreshScheduler(
            AuditProperties properties, final SnapshotRefresher refresher) {
        return new AuditSnapshotRefreshScheduler(refresher, properties.getRefreshIntervalMillis());
    }

    /** 可复用的快照定时刷新触发器；{@code close()} 停止调度。 */
    public static final class AuditSnapshotRefreshScheduler implements DisposableBean {
        private static final Logger log = LoggerFactory.getLogger(AuditSnapshotRefreshScheduler.class);
        private final SnapshotRefresher refresher;
        private final long intervalMillis;
        private final ScheduledExecutorService executor;

        AuditSnapshotRefreshScheduler(SnapshotRefresher refresher, long intervalMillis) {
            this.refresher = refresher;
            this.intervalMillis = intervalMillis;
            if (intervalMillis > 0L) {
                this.executor = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                    @Override public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable, "audit-snapshot-refresher");
                        thread.setDaemon(true);
                        return thread;
                    }
                });
                this.executor.scheduleWithFixedDelay(new Runnable() {
                    @Override public void run() {
                        try {
                            AuditSnapshotRefreshScheduler.this.refresher.refresh();
                        } catch (RuntimeException e) {
                            log.warn("scheduled snapshot refresh failed", e);
                        }
                    }
                }, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
            } else {
                this.executor = null;
            }
        }

        public boolean isScheduled() {
            return executor != null;
        }

        @Override public void destroy() {
            if (executor != null) {
                executor.shutdownNow();
            }
        }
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
    public AuditFailureHandler auditFailureHandler(AuditProperties properties,
                                                   ObjectProvider<AuditMetrics> metrics) {
        String path = properties.getDeadLetter().getPath();
        if (path == null || path.trim().isEmpty()) {
            path = "audit-dead-letter.log";
        }
        return new DeadLetterHandler(new File(path),
                properties.getDeadLetter().getMaxBytes(),
                properties.getDeadLetter().getMaxBackups(),
                metrics.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditExecutor auditExecutor() {
        return new SingleThreadAuditExecutor();
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditDispatcher auditDispatcher(AuditStore store, AuditFailureHandler failureHandler,
                                           AuditProperties properties,
                                           ObjectProvider<AuditMetrics> metrics,
                                           AuditExecutor executor) {
        if (!properties.isAsync()) {
            return new DirectAuditDispatcher(store, failureHandler, 0, metrics.getIfAvailable());
        }
        return new AsyncAuditDispatcher(properties.getQueueCapacity(), properties.getBatchSize(),
                store, failureHandler, properties.getOverflowPolicy(),
                properties.getQueueOfferTimeoutMillis(), metrics.getIfAvailable(), executor);
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditEventPublisher auditEventPublisher(AuditDispatcher dispatcher, AuditProperties properties) {
        return new AuditEventPublisher(dispatcher, properties.getDeliveryPolicy());
    }

    @Bean
    @ConditionalOnMissingBean
    public RenderEngine auditRenderEngine(SpelSandbox sandbox, ObjectProvider<AuditMetrics> metrics) {
        return new RenderEngine(sandbox, metrics.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    public DbRuleMatcher dbRuleMatcher(AuditProperties properties) {
        return new DbRuleMatcher(properties.getCache().getMatchCandidates(),
                properties.getTableAudit().getMaxRows());
    }

    @Bean
    @ConditionalOnMissingBean
    public TableAuditEngine tableAuditEngine(SnapshotManager snapshots, DbRuleMatcher matcher,
                                             SpelSandbox sandbox, RenderEngine renderEngine,
                                             AuditContextProvider contextProvider,
                                             AuditEventPublisher publisher,
                                             ObjectProvider<AuditMetrics> metrics) {
        return new TableAuditEngine(snapshots, matcher, sandbox, renderEngine, contextProvider, publisher,
                metrics.getIfAvailable());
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
    public SpelSandbox spelSandbox(ObjectProvider<AuditFunctionRegistry> functions,
                                   AuditProperties properties) {
        return new SpelSandbox(functions.getIfAvailable(),
                properties.getCache().getExpressions());
    }

    @Bean
    @ConditionalOnMissingBean
    public AuditEngine auditEngine(SnapshotManager snapshots, AuditContextProvider contextProvider,
                                   ObjectProvider<AuditMetrics> metrics, SpelSandbox sandbox,
                                   RenderEngine renderEngine, AuditEventPublisher publisher,
                                   List<AuditCollector> collectors, AuditProperties properties) {
        return new AuditEngine(snapshots,
                new RuleMatcher(properties.getCache().getMatchCandidates()), sandbox,
                new CollectEngine(sandbox, collectors), renderEngine,
                contextProvider, publisher, metrics.getIfAvailable());
    }
}
