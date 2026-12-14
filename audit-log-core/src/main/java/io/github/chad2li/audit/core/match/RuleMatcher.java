package io.github.chad2li.audit.core.match;

import io.github.chad2li.audit.core.config.RuleConfigParser;
import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.model.MethodRuleConfig;
import io.github.chad2li.audit.core.snapshot.CompiledSnapshot;
import io.github.chad2li.audit.core.spi.AuditSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

public class RuleMatcher {
    private static final int DEFAULT_CACHE_SIZE = 4096;

    private final int cacheSize;
    private final Map<CandidateKey, List<SelectedRule>> candidateCache;
    private final AtomicLong evaluations = new AtomicLong();
    private volatile CompiledSnapshot cachedSnapshot;

    public RuleMatcher() {
        this(DEFAULT_CACHE_SIZE);
    }

    /**
     * @param cacheSize 候选缓存上限；超出后按插入顺序淘汰，快照切换时整体清空。
     */
    public RuleMatcher(int cacheSize) {
        this.cacheSize = Math.max(0, cacheSize);
        this.candidateCache = new LinkedHashMap<CandidateKey, List<SelectedRule>>(16, 0.75f, true);
    }

    public List<SelectedRule> candidates(AuditSnapshot snapshot, String tenantId, MethodInfo method) {
        if (snapshot instanceof CompiledSnapshot) {
            return candidates((CompiledSnapshot) snapshot, tenantId, method);
        }
        return evaluate(snapshot, tenantId, method);
    }

    public List<SelectedRule> candidates(CompiledSnapshot snapshot, String tenantId, MethodInfo method) {
        if (snapshot == null || method == null || cacheSize == 0) {
            return evaluate(snapshot, tenantId, method);
        }
        CandidateKey key = new CandidateKey(nullToEmpty(tenantId), method);
        synchronized (candidateCache) {
            syncSnapshot(snapshot);
            List<SelectedRule> cached = candidateCache.get(key);
            if (cached != null) {
                return cached;
            }
        }
        List<SelectedRule> computed = evaluate(snapshot, tenantId, method);
        List<SelectedRule> immutable = Collections.unmodifiableList(computed);
        synchronized (candidateCache) {
            syncSnapshot(snapshot);
            if (cachedSnapshot != snapshot) {
                // 计算期间快照已切换：结果属于旧快照，不写入新快照的缓存。
                return immutable;
            }
            candidateCache.put(key, immutable);
            while (candidateCache.size() > cacheSize) {
                Object eldest = candidateCache.keySet().iterator().next();
                candidateCache.remove(eldest);
            }
        }
        return immutable;
    }

    private void syncSnapshot(CompiledSnapshot snapshot) {
        if (cachedSnapshot != snapshot) {
            candidateCache.clear();
            cachedSnapshot = snapshot;
        }
    }

    private List<SelectedRule> evaluate(AuditSnapshot snapshot, String tenantId, MethodInfo method) {
        if (snapshot == null || method == null) {
            return Collections.emptyList();
        }
        evaluations.incrementAndGet();
        AuditSnapshot view = snapshot.forTenant(tenantId);
        Map<Long, AuditRule> bestPerItem = new LinkedHashMap<Long, AuditRule>();
        for (AuditRule rule : view.defaultRules()) {
            if (!rule.isEnabled() || rule.getItemId() == null) {
                continue;
            }
            if (rule.getTargetType() != AuditRule.TargetType.METHOD) {
                continue;
            }
            if (!matchesSnapshotRule(snapshot, rule, method)) {
                continue;
            }
            AuditRule current = bestPerItem.get(rule.getItemId());
            if (current == null || compareRule(rule, current) < 0) {
                bestPerItem.put(rule.getItemId(), rule);
            }
        }
        List<SelectedRule> result = new ArrayList<SelectedRule>();
        for (Map.Entry<Long, AuditRule> entry : bestPerItem.entrySet()) {
            AuditItem item = view.items().get(entry.getKey());
            if (item != null && item.isEnabled()) {
                result.add(new SelectedRule(item, entry.getValue()));
            }
        }
        Collections.sort(result, new Comparator<SelectedRule>() {
            @Override
            public int compare(SelectedRule a, SelectedRule b) {
                int p = Integer.compare(a.item().getPriority(), b.item().getPriority());
                if (p != 0) {
                    return p;
                }
                String ac = a.item().getItemCode() == null ? "" : a.item().getItemCode();
                String bc = b.item().getItemCode() == null ? "" : b.item().getItemCode();
                return ac.compareTo(bc);
            }
        });
        return result;
    }

    private boolean matchesSnapshotRule(AuditSnapshot snapshot, AuditRule rule, MethodInfo method) {
        if (snapshot instanceof CompiledSnapshot) {
            return ((CompiledSnapshot) snapshot).matches(rule, method);
        }
        return matches(rule, method);
    }

    private int compareRule(AuditRule a, AuditRule b) {
        int p = Integer.compare(a.getPriority(), b.getPriority());
        if (p != 0) {
            return p;
        }
        String ac = a.getRuleCode() == null ? "" : a.getRuleCode();
        String bc = b.getRuleCode() == null ? "" : b.getRuleCode();
        return ac.compareTo(bc);
    }

    /**
     * 未编译快照的回退匹配。生产路径使用 {@link CompiledSnapshot}，不会走到这里。
     */
    public static boolean matches(AuditRule rule, MethodInfo method) {
        MethodRuleConfig config;
        try {
            config = RuleConfigParser.parseMethod(rule);
        } catch (RuntimeException e) {
            return false;
        }
        return matches(config, method);
    }

    public static boolean matches(MethodRuleConfig config, MethodInfo method) {
        if (!isBlank(config.getExcludePattern())
                && (wildcard(config.getExcludePattern(), method.getClassName())
                || wildcard(config.getExcludePattern(), method.getMethodName()))) {
            return false;
        }
        if (!isBlank(config.getClassPattern()) && !wildcard(config.getClassPattern(), method.getClassName())) {
            return false;
        }
        if (!isBlank(config.getMethodPattern()) && !wildcard(config.getMethodPattern(), method.getMethodName())) {
            return false;
        }
        if (!isBlank(config.getAnnotationPattern())) {
            boolean found = false;
            for (String annotation : method.getAnnotationNames()) {
                if (wildcard(config.getAnnotationPattern(), annotation)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        List<String> argPatterns = config.getArgsTypePatterns();
        if (argPatterns != null && !argPatterns.isEmpty()) {
            List<String> actual = method.getParameterTypeNames();
            if (actual.size() != argPatterns.size()) {
                return false;
            }
            for (int i = 0; i < actual.size(); i++) {
                if (!wildcard(argPatterns.get(i), actual.get(i))) {
                    return false;
                }
            }
        }
        return isBlank(config.getReturnTypePattern())
                || wildcard(config.getReturnTypePattern(), method.getReturnTypeName());
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    static boolean wildcard(String glob, String text) {
        if (glob == null || text == null) {
            return false;
        }
        return Pattern.compile(toRegex(glob)).matcher(text).matches();
    }

    /** 实际规则扫描次数；命中缓存不计数。仅用于测试与诊断。 */
    long evaluationCount() {
        return evaluations.get();
    }

    public static String toRegex(String glob) {
        StringBuilder sb = new StringBuilder("^");
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                sb.append(".*");
            } else if (c == '?') {
                sb.append('.');
            } else if (c == '.') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '.') {
                    sb.append("\\..*");
                    i++;
                } else {
                    sb.append("\\.");
                }
            } else if ("\\[](){}^$+|".indexOf(c) >= 0) {
                sb.append('\\').append(c);
            } else {
                sb.append(c);
            }
        }
        sb.append('$');
        return sb.toString();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static final class CandidateKey {
        private final String tenantId;
        private final MethodInfo method;

        private CandidateKey(String tenantId, MethodInfo method) {
            this.tenantId = tenantId;
            this.method = method;
        }

        @Override public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof CandidateKey)) {
                return false;
            }
            CandidateKey that = (CandidateKey) other;
            return tenantId.equals(that.tenantId) && method.equals(that.method);
        }

        @Override public int hashCode() {
            return 31 * tenantId.hashCode() + method.hashCode();
        }
    }
}
