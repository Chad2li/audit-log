package io.github.chad2li.audit.core.spel;

import org.springframework.expression.Expression;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 有界 LRU 表达式缓存。超过上限按插入顺序淘汰；快照切换时整体清空。
 */
public class ExpressionCache {
    public static final int DEFAULT_MAX_SIZE = 4096;

    private final int maxSize;
    private final Map<String, Expression> cache;

    public ExpressionCache() {
        this(DEFAULT_MAX_SIZE);
    }

    public ExpressionCache(int maxSize) {
        this.maxSize = Math.max(0, maxSize);
        this.cache = new LinkedHashMap<String, Expression>(16, 0.75f, false);
    }

    public Expression get(String expression, ExpressionFactory factory) {
        if (maxSize == 0) {
            return factory.create(expression);
        }
        synchronized (cache) {
            Expression cached = cache.get(expression);
            if (cached != null) {
                return cached;
            }
            Expression created = factory.create(expression);
            cache.put(expression, created);
            while (cache.size() > maxSize) {
                Object eldest = cache.keySet().iterator().next();
                cache.remove(eldest);
            }
            return created;
        }
    }

    public int size() {
        synchronized (cache) {
            return cache.size();
        }
    }

    public void clear() {
        synchronized (cache) {
            cache.clear();
        }
    }

    public interface ExpressionFactory {
        Expression create(String expression);
    }
}
