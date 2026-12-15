package io.github.chad2li.audit.core.snapshot;

import io.github.chad2li.audit.core.config.CompiledCollectConfig;
import io.github.chad2li.audit.core.config.RuleConfigParser;
import io.github.chad2li.audit.core.match.RuleMatcher;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.DbCollectConfig;
import io.github.chad2li.audit.core.model.DbRuleConfig;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.model.MethodRuleConfig;
import io.github.chad2li.audit.core.spi.AuditConfigException;
import io.github.chad2li.audit.core.spi.AuditSnapshot;

import java.util.Collections;
// Note: imports kept below in alphabetical-ish order
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 快照的内部编译形态：原始快照 + 构建期解析校验后的规则配置 + 有界租户视图。
 *
 * <p>不进入 {@link AuditSnapshot} SPI；{@link SnapshotManager#current()} 返回本类型，
 * 使匹配与事件构建阶段不再重复解析 JSON/glob。</p>
 */
public final class CompiledSnapshot implements AuditSnapshot {
    private final AuditSnapshot delegate;
    private final String contentHash;
    private final long revision;
    private final Map<AuditRule, MethodRuleConfig> methodConfigs =
            new IdentityHashMap<AuditRule, MethodRuleConfig>();
    private final Map<AuditRule, DbRuleConfig> dbConfigs =
            new IdentityHashMap<AuditRule, DbRuleConfig>();
    private final Map<AuditRule, DbCollectConfig> dbCollects =
            new IdentityHashMap<AuditRule, DbCollectConfig>();
    private final Map<AuditRule, MethodPatterns> patterns =
            new IdentityHashMap<AuditRule, MethodPatterns>();
    private final Map<AuditRule, CompiledCollectConfig> methodCollects =
            new IdentityHashMap<AuditRule, CompiledCollectConfig>();
    private boolean hasEnabledDbRules;
    private final int tenantViewLimit;
    private final Map<String, AuditSnapshot> tenantViews;

    public CompiledSnapshot(AuditSnapshot delegate, String contentHash, int tenantViewLimit) {
        this.delegate = delegate;
        this.contentHash = contentHash;
        this.revision = ContentHash.revision(contentHash);
        this.tenantViewLimit = Math.max(0, tenantViewLimit);
        this.tenantViews = new LinkedHashMap<String, AuditSnapshot>(16, 0.75f, true);
        compileAll();
        validatePrimaryKeys();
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

    public boolean hasEnabledDbRules() {
        return hasEnabledDbRules;
    }

    public MethodRuleConfig methodConfig(AuditRule rule) {
        return methodConfigs.get(rule);
    }

    public DbRuleConfig dbConfig(AuditRule rule) {
        return dbConfigs.get(rule);
    }

    public DbCollectConfig dbCollect(AuditRule rule) {
        return dbCollects.get(rule);
    }

    public CompiledCollectConfig methodCollect(AuditRule rule) {
        return methodCollects.get(rule);
    }

    @Override
    public AuditSnapshot forTenant(String tenantId) {
        String tid = tenantId == null ? "" : tenantId;
        synchronized (tenantViews) {
            AuditSnapshot cached = tenantViews.get(tid);
            if (cached != null) {
                return cached;
            }
            AuditSnapshot computed = SnapshotCompiler.forTenant(delegate, tid);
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

    /** 当前缓存的租户视图数量；仅用于测试与诊断。 */
    int tenantViewCount() {
        synchronized (tenantViews) {
            return tenantViews.size();
        }
    }

    /** 使用构建期编译的 glob 判断规则是否匹配；未编译的规则回退到按需解析。 */
    public boolean matches(AuditRule rule, MethodInfo method) {
        MethodPatterns compiled = patterns.get(rule);
        if (compiled == null) {
            return RuleMatcher.matches(rule, method);
        }
        return compiled.matches(method);
    }

    private void compileAll() {
        for (AuditRule rule : defaultRules()) {
            compile(rule);
        }
        for (List<AuditRule> rules : tenantRules().values()) {
            for (AuditRule rule : rules) {
                compile(rule);
            }
        }
    }

    private void compile(AuditRule rule) {
        if (rule == null || !rule.isEnabled()) {
            return;
        }
        if (rule.getTargetType() == null) {
            throw new AuditConfigException("rule " + rule.getRuleCode() + ": targetType is required");
        }
        switch (rule.getTargetType()) {
            case DB:
                if (dbConfigs.containsKey(rule)) {
                    return;
                }
                dbConfigs.put(rule, RuleConfigParser.parseDb(rule));
                dbCollects.put(rule, RuleConfigParser.parseDbCollect(rule));
                hasEnabledDbRules = true;
                break;
            case METHOD:
                if (methodConfigs.containsKey(rule)) {
                    return;
                }
                MethodRuleConfig method = RuleConfigParser.parseMethod(rule);
                RuleConfigParser.validateMethodCollect(rule);
                methodConfigs.put(rule, method);
                methodCollects.put(rule, CompiledCollectConfig.parse(rule.getCollectJson(), rule));
                try {
                    patterns.put(rule, new MethodPatterns(method));
                } catch (PatternSyntaxException e) {
                    throw new AuditConfigException("rule " + rule.getRuleCode()
                            + ": invalid audit glob pattern: " + e.getPattern(), e);
                }
                break;
            default:
                throw new AuditConfigException("rule " + rule.getRuleCode()
                        + ": unsupported target type " + rule.getTargetType());
        }
    }

    private void validatePrimaryKeys() {
        Set<String> tenants = new LinkedHashSet<String>();
        tenants.add("");
        if (tenantRules() != null) {
            tenants.addAll(tenantRules().keySet());
        }
        for (String tenant : tenants) {
            Map<String, AuditRule> merged = new LinkedHashMap<String, AuditRule>();
            for (AuditRule rule : SnapshotCompiler.tenantRules(defaultRules(), tenantRules(), tenant)) {
                merged.put(ruleKey(rule), rule);
            }
            Map<String, String> primaryKeys = new HashMap<String, String>();
            Map<String, String> ruleByTable = new HashMap<String, String>();
            for (AuditRule rule : merged.values()) {
                if (!rule.isEnabled() || rule.getTargetType() != AuditRule.TargetType.DB) {
                    continue;
                }
                DbRuleConfig db = dbConfigs.get(rule);
                DbCollectConfig collect = dbCollects.get(rule);
                if (db == null || collect == null) {
                    continue;
                }
                String existing = primaryKeys.get(db.getTable());
                if (existing != null && !existing.equals(collect.getPrimaryKey())) {
                    throw new AuditConfigException("rule " + rule.getRuleCode()
                            + ": conflicting primaryKey for table " + db.getTable()
                            + " in tenant '" + tenant + "': " + existing + " vs "
                            + collect.getPrimaryKey() + " (rule " + ruleByTable.get(db.getTable()) + ")");
                }
                if (existing == null) {
                    primaryKeys.put(db.getTable(), collect.getPrimaryKey());
                    ruleByTable.put(db.getTable(), String.valueOf(rule.getRuleCode()));
                }
            }
        }
    }

    private static String ruleKey(AuditRule rule) {
        return rule.getRuleCode() == null
                ? "identity:" + System.identityHashCode(rule)
                : "code:" + rule.getRuleCode();
    }

    private static final class MethodPatterns {
        private final Pattern exclude;
        private final Pattern clazz;
        private final Pattern method;
        private final Pattern annotation;
        private final Pattern[] args;
        private final Pattern returnType;

        private MethodPatterns(MethodRuleConfig config) {
            this.exclude = compile(config.getExcludePattern());
            this.clazz = compile(config.getClassPattern());
            this.method = compile(config.getMethodPattern());
            this.annotation = compile(config.getAnnotationPattern());
            List<String> argPatterns = config.getArgsTypePatterns();
            if (argPatterns == null || argPatterns.isEmpty()) {
                this.args = null;
            } else {
                this.args = new Pattern[argPatterns.size()];
                for (int i = 0; i < argPatterns.size(); i++) {
                    this.args[i] = compile(argPatterns.get(i));
                }
            }
            this.returnType = compile(config.getReturnTypePattern());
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
