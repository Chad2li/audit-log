package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 快照的内部编译形态：原始快照 + 构建期编译好的 glob + 有界租户视图。
 *
 * <p>不进入 {@link AuditSnapshot} SPI；{@link SnapshotManager#current()} 返回本类型，
 * 使匹配阶段不再重复解析 glob。</p>
 */
public final class CompiledSnapshot implements AuditSnapshot {
    private final AuditSnapshot delegate;
    private final String contentHash;
    private final long revision;
    private final Map<AuditRule, RulePatterns> patterns =
            new IdentityHashMap<AuditRule, RulePatterns>();
    private final int tenantViewLimit;
    private final Map<String, AuditSnapshot> tenantViews;

    public CompiledSnapshot(AuditSnapshot delegate, String contentHash, int tenantViewLimit) {
        this.delegate = delegate;
        this.contentHash = contentHash;
        this.revision = ContentHash.revision(contentHash);
        this.tenantViewLimit = Math.max(0, tenantViewLimit);
        this.tenantViews = new LinkedHashMap<String, AuditSnapshot>(16, 0.75f, true);
        compileAll();
    }

    public static CompiledSnapshot empty() {
        return new CompiledSnapshot(new DefaultAuditSnapshot(0L,
                Collections.<AuditRule>emptyList(), Collections.<String, List<AuditRule>>emptyMap(),
                Collections.<Long, AuditItem>emptyMap()), "", 0);
    }

    public String contentHash() {
        return contentHash;
    }

    @Override public long revision() { return revision; }
    @Override public List<AuditRule> defaultRules() { return delegate.defaultRules(); }
    @Override public Map<String, List<AuditRule>> tenantRules() { return delegate.tenantRules(); }
    @Override public Map<Long, AuditItem> items() { return delegate.items(); }

    @Override
    public AuditSnapshot forTenant(String tenantId) {
        String tid = tenantId == null ? "" : tenantId;
        synchronized (tenantViews) {
            AuditSnapshot cached = tenantViews.get(tid);
            if (cached != null) {
                return cached;
            }
            AuditSnapshot computed = delegate.forTenant(tid);
            if (tenantViewLimit > 0) {
                tenantViews.put(tid, computed);
                while (tenantViews.size() > tenantViewLimit) {
                    Object eldest = tenantViews.keySet().iterator().next();
                    tenantViews.remove(eldest);
                }
            }
            return computed;
        }
    }

    /** 使用构建期编译的 glob 判断规则是否匹配；未编译的规则回退到按需编译。 */
    /** 当前缓存的租户视图数量；仅用于测试与诊断。 */
    int tenantViewCount() {
        synchronized (tenantViews) {
            return tenantViews.size();
        }
    }

    public boolean matches(AuditRule rule, MethodInfo method) {
        RulePatterns compiled = patterns.get(rule);
        if (compiled == null) {
            return RuleMatcher.matches(rule, method);
        }
        return compiled.matches(method);
    }

    private void compileAll() {
        try {
            for (AuditRule rule : defaultRules()) {
                compile(rule);
            }
            for (List<AuditRule> rules : tenantRules().values()) {
                for (AuditRule rule : rules) {
                    compile(rule);
                }
            }
        } catch (PatternSyntaxException e) {
            throw new AuditConfigException("invalid audit glob pattern: " + e.getPattern(), e);
        }
    }

    private void compile(AuditRule rule) {
        if (rule == null || patterns.containsKey(rule)) {
            return;
        }
        patterns.put(rule, new RulePatterns(rule));
    }

    private static final class RulePatterns {
        private final Pattern exclude;
        private final Pattern clazz;
        private final Pattern method;
        private final Pattern annotation;
        private final Pattern[] args;
        private final Pattern returnType;

        private RulePatterns(AuditRule rule) {
            this.exclude = compile(rule.getExcludePattern());
            this.clazz = compile(rule.getClassPattern());
            this.method = compile(rule.getMethodPattern());
            this.annotation = compile(rule.getAnnotationPattern());
            List<String> argPatterns = rule.getArgsTypePatterns();
            if (argPatterns == null || argPatterns.isEmpty()) {
                this.args = null;
            } else {
                this.args = new Pattern[argPatterns.size()];
                for (int i = 0; i < argPatterns.size(); i++) {
                    this.args[i] = compile(argPatterns.get(i));
                }
            }
            this.returnType = compile(rule.getReturnTypePattern());
        }

        private boolean matches(MethodInfo methodInfo) {
            if (exclude != null && (matches(exclude, methodInfo.getClassName())
                    || matches(exclude, methodInfo.getMethodName()))) {
                return false;
            }
            if (clazz != null && !matches(clazz, methodInfo.getClassName())) {
                return false;
            }
            if (method != null && !matches(method, methodInfo.getMethodName())) {
                return false;
            }
            if (annotation != null) {
                boolean found = false;
                for (String name : methodInfo.getAnnotationNames()) {
                    if (matches(annotation, name)) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    return false;
                }
            }
            if (args != null) {
                List<String> actual = methodInfo.getParameterTypeNames();
                if (actual.size() != args.length) {
                    return false;
                }
                for (int i = 0; i < args.length; i++) {
                    if (!matches(args[i], actual.get(i))) {
                        return false;
                    }
                }
            }
            return returnType == null || matches(returnType, methodInfo.getReturnTypeName());
        }

        private static boolean matches(Pattern pattern, String text) {
            return text != null && pattern.matcher(text).matches();
        }

        private static Pattern compile(String glob) {
            if (glob == null || glob.trim().isEmpty()) {
                return null;
            }
            return Pattern.compile(RuleMatcher.toRegex(glob));
        }
    }
}
