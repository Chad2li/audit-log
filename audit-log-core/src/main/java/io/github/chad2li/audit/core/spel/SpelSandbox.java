package io.github.chad2li.audit.core.spel;

import org.springframework.context.expression.MapAccessor;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.expression.MethodExecutor;
import org.springframework.expression.MethodResolver;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.DataBindingPropertyAccessor;
import org.springframework.expression.spel.support.ReflectiveMethodResolver;
import org.springframework.expression.spel.support.SimpleEvaluationContext;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public class SpelSandbox {
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ExpressionCache cache;
    private final Object functionLock = new Object();
    private volatile FunctionSet functionSet;
    private final ThreadLocal<ContextHolder> contexts = new ThreadLocal<ContextHolder>();
    private final AtomicLong snapshotRevision = new AtomicLong(Long.MIN_VALUE);

    public SpelSandbox() {
        this((AuditFunctionRegistry) null);
    }

    public SpelSandbox(AuditFunctionRegistry registry) {
        this(registry, ExpressionCache.DEFAULT_MAX_SIZE);
    }

    public SpelSandbox(AuditFunctionRegistry registry, int expressionCacheSize) {
        Map<String, Object> initial = registry == null
                ? Collections.<String, Object>emptyMap()
                : registry.functions();
        this.functionSet = buildFunctionSet(initial);
        this.cache = new ExpressionCache(expressionCacheSize);
    }

    /**
     * 原子注册一个额外函数/命名空间。已注册对象以变量形式暴露并加入方法调用白名单；
     * SpEL 每次求值读取同一份不可变快照，不会出现“变量可见但方法不可调用”。
     */
    public void registerFunction(String name, Object function) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("function name must not be blank");
        }
        if (function == null) {
            throw new IllegalArgumentException("function must not be null: " + name);
        }
        synchronized (functionLock) {
            Map<String, Object> copy = new LinkedHashMap<String, Object>(functionSet.functions);
            copy.put(name.trim(), function);
            functionSet = buildFunctionSet(copy);
        }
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
            FunctionSet fs = functionSet;
            ContextHolder holder = contextFor(fs);
            SimpleEvaluationContext context = holder.context;
            for (String stale : holder.variableNames) {
                if (variables == null || !variables.containsKey(stale)) {
                    if (!fs.functions.containsKey(stale)) {
                        context.setVariable(stale, null);
                    }
                }
            }
            Set<String> names = new HashSet<String>();
            if (variables != null) {
                for (Map.Entry<String, Object> entry : variables.entrySet()) {
                    context.setVariable(entry.getKey(), entry.getValue());
                    names.add(entry.getKey());
                }
            }
            for (Map.Entry<String, Object> entry : fs.functions.entrySet()) {
                context.setVariable(entry.getKey(), entry.getValue());
                names.add(entry.getKey());
            }
            holder.variableNames = names;
            return compiled.getValue(context, type);
        } catch (AuditSpelException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new AuditSpelException("SpEL evaluate failed: " + trimmed, e);
        }
    }

    private ContextHolder contextFor(FunctionSet fs) {
        ContextHolder holder = contexts.get();
        if (holder == null || holder.functionSet != fs) {
            SimpleEvaluationContext context = SimpleEvaluationContext
                    .forPropertyAccessors(new MapAccessor(), DataBindingPropertyAccessor.forReadOnlyAccess())
                    .withMethodResolvers(fs.methodResolver)
                    .build();
            holder = new ContextHolder(fs, context);
            contexts.set(holder);
        }
        return holder;
    }

    private static FunctionSet buildFunctionSet(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>(source);
        copy = Collections.unmodifiableMap(copy);
        return new FunctionSet(copy);
    }

    /** 快照版本订阅：版本变化时清空表达式缓存，由引擎在取到新快照后调用。 */
    public void useSnapshot(long revision) {
        long current = snapshotRevision.get();
        if (current != revision) {
            synchronized (snapshotRevision) {
                if (snapshotRevision.get() != revision) {
                    snapshotRevision.set(revision);
                    cache.clear();
                }
            }
        }
    }

    public int cachedExpressions() {
        return cache.size();
    }

    public void clearCache() {
        cache.clear();
        contexts.remove();
    }

    private static final class FunctionSet {
        private final Map<String, Object> functions;
        private final MethodResolver methodResolver;

        private FunctionSet(Map<String, Object> functions) {
            this.functions = functions;
            this.methodResolver = new WhitelistMethodResolver(functions.values());
        }
    }

    private static final class ContextHolder {
        private final FunctionSet functionSet;
        private final SimpleEvaluationContext context;
        private Set<String> variableNames = Collections.emptySet();

        private ContextHolder(FunctionSet functionSet, SimpleEvaluationContext context) {
            this.functionSet = functionSet;
            this.context = context;
        }
    }

    private static final class WhitelistMethodResolver implements MethodResolver {
        private final ReflectiveMethodResolver delegate = new ReflectiveMethodResolver();
        private final Set<Object> allowed = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());

        private WhitelistMethodResolver(Collection<Object> functions) {
            allowed.addAll(functions);
        }

        @Override
        public MethodExecutor resolve(EvaluationContext context,
                                      final Object targetObject, final String name,
                                      List<org.springframework.core.convert.TypeDescriptor> argumentTypes) {
            if (!allowed.contains(targetObject)) {
                return null;
            }
            if (targetObject instanceof SpelDynamicFunction) {
                final SpelDynamicFunction function = (SpelDynamicFunction) targetObject;
                return new MethodExecutor() {
                    @Override public org.springframework.expression.TypedValue execute(
                            EvaluationContext ctx, Object target, Object... arguments) {
                        return new org.springframework.expression.TypedValue(function.invoke(name, arguments));
                    }
                };
            }
            try {
                return delegate.resolve(context, targetObject, name, argumentTypes);
            } catch (org.springframework.expression.AccessException e) {
                return null;
            }
        }
    }
}
