package io.github.chad2li.audit.core.spel;

import org.springframework.expression.Expression;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class ExpressionCache {
    private final ConcurrentMap<String, Expression> cache = new ConcurrentHashMap<String, Expression>();

    public Expression get(String expression, ExpressionFactory factory) {
        Expression cached = cache.get(expression);
        if (cached != null) {
            return cached;
        }
        Expression created = factory.create(expression);
        Expression previous = cache.putIfAbsent(expression, created);
        return previous == null ? created : previous;
    }

    public int size() {
        return cache.size();
    }

    public void clear() {
        cache.clear();
    }

    public interface ExpressionFactory {
        Expression create(String expression);
    }
}
