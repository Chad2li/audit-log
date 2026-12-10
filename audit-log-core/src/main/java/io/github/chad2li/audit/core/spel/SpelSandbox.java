package io.github.chad2li.audit.core.spel;

import io.github.chad2li.audit.core.spi.AuditCollector;
import org.springframework.context.expression.MapAccessor;
import org.springframework.expression.Expression;
import org.springframework.expression.MethodExecutor;
import org.springframework.expression.MethodResolver;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.DataBindingPropertyAccessor;
import org.springframework.expression.spel.support.ReflectiveMethodResolver;
import org.springframework.expression.spel.support.SimpleEvaluationContext;

import java.util.List;
import java.util.Map;

public class SpelSandbox {
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ExpressionCache cache = new ExpressionCache();
    private final FnFunctions fn = new FnFunctions();
    private final MethodResolver methodResolver = new WhitelistMethodResolver();

    public Object evaluate(String expression, Map<String, Object> variables) {
        return evaluate(expression, variables, Object.class);
    }

    public <T> T evaluate(String expression, Map<String, Object> variables, Class<T> type) {
        if (expression == null || expression.trim().isEmpty()) {
            return null;
        }
        String trimmed = expression.trim();
        reject(trimmed);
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
            context.setVariable("fn", fn);
            return compiled.getValue(context, type);
        } catch (AuditSpelException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AuditSpelException("SpEL evaluate failed: " + trimmed, e);
        }
    }

    private void reject(String expression) {
        if (expression.contains("T(") || expression.contains("new ") || expression.contains("@")) {
            throw new AuditSpelException("forbidden SpEL expression: " + expression);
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

        @Override
        public MethodExecutor resolve(org.springframework.expression.EvaluationContext context,
                                      Object targetObject, String name,
                                      List<org.springframework.core.convert.TypeDescriptor> argumentTypes) {
            if (targetObject instanceof FnFunctions || targetObject instanceof AuditCollector) {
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
