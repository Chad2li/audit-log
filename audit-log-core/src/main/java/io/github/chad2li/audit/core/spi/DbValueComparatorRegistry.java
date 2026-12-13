package io.github.chad2li.audit.core.spi;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 列级比较器注册表。运行期按 {@code (table, column)} 查缓存，不逐次做支持性判断。
 *
 * <p>解析优先级：精确表 + 精确列 → 精确表 + {@code *} → {@code *} + 精确列 →
 * {@code *} + {@code *}。表名、列名统一按小写匹配。</p>
 *
 * <p>Spring 环境下由自动配置收集所有 {@link DbColumnComparator} Bean 并调用
 * {@link #registerAll(Map, DbValueComparator)}；非 Spring 环境可手动使用本类。</p>
 *
 * <p>查询与注册可以并发进行：查询使用读锁并从缓存解析，注册使用写锁并清空缓存，
 * 避免查询线程在注册瞬间把旧结果（尤其是“无比较器”）永久写入缓存。</p>
 */
public final class DbValueComparatorRegistry {
    private static final String ANY = "*";
    public static final int DEFAULT_CACHE_MAX_SIZE = 8192;

    private final ConcurrentMap<String, DbValueComparator> comparators =
            new ConcurrentHashMap<String, DbValueComparator>();
    private final Map<String, Optional<DbValueComparator>> cache =
            new LinkedHashMap<String, Optional<DbValueComparator>>(16, 0.75f, false);
    private final int cacheMaxSize;
    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    public DbValueComparatorRegistry() {
        this(DEFAULT_CACHE_MAX_SIZE);
    }

    public DbValueComparatorRegistry(int cacheMaxSize) {
        this.cacheMaxSize = Math.max(0, cacheMaxSize);
    }

    public void register(String table, String column, DbValueComparator comparator) {
        if (comparator == null) {
            throw new IllegalArgumentException("comparator must not be null");
        }
        lock.writeLock().lock();
        try {
            String key = key(table, column);
            DbValueComparator existing = comparators.putIfAbsent(key, comparator);
            if (existing != null && existing != comparator) {
                throw new IllegalArgumentException("duplicate comparator binding: "
                        + normalize(table) + "." + normalize(column));
            }
            synchronized (cache) {
                cache.clear();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * 批量注册。先整体校验，再写入，避免重复绑定导致半注册状态。
     */
    public void registerAll(Map<String, Set<String>> bindings, DbValueComparator comparator) {
        if (bindings == null || bindings.isEmpty()) {
            return;
        }
        if (comparator == null) {
            throw new IllegalArgumentException("comparator must not be null");
        }
        lock.writeLock().lock();
        try {
            Map<String, DbValueComparator> pending = new LinkedHashMap<String, DbValueComparator>();
            for (Map.Entry<String, Set<String>> entry : bindings.entrySet()) {
                if (entry.getValue() == null) {
                    continue;
                }
                for (String column : entry.getValue()) {
                    if (column == null || column.trim().isEmpty()) {
                        continue;
                    }
                    String key = key(entry.getKey(), column);
                    DbValueComparator existing = comparators.get(key);
                    if (existing != null && existing != comparator) {
                        throw new IllegalArgumentException("duplicate comparator binding: "
                                + normalize(entry.getKey()) + "." + normalize(column));
                    }
                    DbValueComparator previous = pending.get(key);
                    if (previous != null && previous != comparator) {
                        throw new IllegalArgumentException("duplicate comparator binding: "
                                + normalize(entry.getKey()) + "." + normalize(column));
                    }
                    pending.put(key, comparator);
                }
            }
            if (!pending.isEmpty()) {
                comparators.putAll(pending);
                synchronized (cache) {
                    cache.clear();
                }
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * @return 该列注册的比较器；没有时返回 {@code null}。
     */
    public DbValueComparator get(String table, String column) {
        if (table == null || column == null) {
            return null;
        }
        String normalizedTable = normalize(table);
        String normalizedColumn = normalize(column);
        String cacheKey = normalizedTable + '\u0000' + normalizedColumn;
        lock.readLock().lock();
        try {
            synchronized (cache) {
                Optional<DbValueComparator> cached = cache.get(cacheKey);
                if (cached == null) {
                    cached = Optional.ofNullable(resolve(normalizedTable, normalizedColumn));
                    if (cacheMaxSize > 0) {
                        cache.put(cacheKey, cached);
                        if (cache.size() > cacheMaxSize) {
                            java.util.Iterator<String> eldest = cache.keySet().iterator();
                            eldest.next();
                            eldest.remove();
                        }
                    }
                }
                return cached.orElse(null);
            }
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean isEmpty() {
        return comparators.isEmpty();
    }

    private DbValueComparator resolve(String table, String column) {
        DbValueComparator comparator = comparators.get(key(table, column));
        if (comparator != null) {
            return comparator;
        }
        comparator = comparators.get(key(table, ANY));
        if (comparator != null) {
            return comparator;
        }
        comparator = comparators.get(key(ANY, column));
        if (comparator != null) {
            return comparator;
        }
        return comparators.get(key(ANY, ANY));
    }

    private static String key(String table, String column) {
        return normalize(table) + '\u0000' + normalize(column);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
