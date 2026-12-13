package io.github.chad2li.audit.core.spel;

import org.springframework.context.expression.MapAccessor;
import org.springframework.expression.Expression;
import org.springframework.expression.MethodExecutor;
import org.springframework.expression.MethodResolver;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.DataBindingPropertyAccessor;
import org.springframework.expression.spel.support.ReflectiveMethodResolver;
import org.springframework.expression.spel.support.SimpleEvaluationContext;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SpelSandbox {
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ExpressionCache cache;
    private final Map<String, Object> functions;
    private final MethodResolver methodResolver;

    public SpelSandbox() {
        this((AuditFunctionRegistry) null);
    }

    public SpelSandbox(AuditFunctionRegistry registry) {
        this(registry, ExpressionCache.DEFAULT_MAX_SIZE);
    }

    public SpelSandbox(AuditFunctionRegistry registry, int expressionCacheSize) {
        this.functions = registry == null
                ? Collections.<String, Object>emptyMap() : registry.functions();
        this.methodResolver = new WhitelistMethodResolver(functions.values());
        this.cache = new ExpressionCache(expressionCacheSize);
    }

    public Object evaluate(String expression, Map<String, Object> variables) {
        return evaluate(expression, variables, Object.class);
    }

    public <T> T evaluate(String expression, Map<String, Object> variables, Class<T> type) {
        if (expression == null || expression.trim().isEmpty()) {
            return null;
        }
        String trimmed = expression.trim();
        try {
            final String source = trimmed;
            Expression compiled = cache.get(source, new ExpressionCache.ExpressionFactory() {
                @Override public Expression create(String value) { return parser.parseExpression(value); }
            });
            SimpleEvaluationContext context = SimpleEvaluationContext
                    .forPropertyAccessors(new MapAccessor(), DataBindingPropertyAccessor.forReadOnlyAccess())
                    .withMethodResolvers(methodResolver)
                    .build();
            if (variables != null) {
                for (Map.Entry<String, Object> entry : variables.entrySet()) {
                    context.setVariable(entry.getKey(), entry.getValue());
                }
            }
            for (Map.Entry<String, Object> entry : functions.entrySet()) {
                context.setVariable(entry.getKey(), entry.getValue());
            }
            return compiled.getValue(context, type);
        } catch (AuditSpelException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AuditSpelException("SpEL evaluate failed: " + trimmed, e);
        }
    }

    public int cachedExpressions() {
        return cache.size();
    }

    public void clearCache() {
        cache.clear();
    }

    private static final class WhitelistMethodResolver implements MethodResolver {
        private final ReflectiveMethodResolver delegate = new ReflectiveMethodResolver();
        private final Set<Object> allowed = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());

        private WhitelistMethodResolver(Collection<Object> functions) {
            allowed.addAll(functions);
        }

        @Override
        public MethodExecutor resolve(org.springframework.expression.EvaluationContext context,
                                      Object targetObject, String name,
                                      List<org.springframework.core.convert.TypeDescriptor> argumentTypes) {
            if (allowed.contains(targetObject)) {
                try {
                    return delegate.resolve(context, targetObject, name, argumentTypes);
                } catch (org.springframework.expression.AccessException e) {
                    return null;
                }
            }
            return null;
        }
    }
}
