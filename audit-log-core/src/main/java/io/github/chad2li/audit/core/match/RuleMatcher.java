package io.github.chad2li.audit.core.match;

import io.github.chad2li.audit.core.model.AuditItem;
import io.github.chad2li.audit.core.model.AuditRule;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.spi.AuditSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public class RuleMatcher {

    private final Map<String, Pattern> patternCache = new java.util.concurrent.ConcurrentHashMap<String, Pattern>();
    private volatile AuditSnapshot cachedSnapshot;
    private final Map<String, AuditSnapshot> tenantViews =
            new java.util.concurrent.ConcurrentHashMap<String, AuditSnapshot>();

    public List<SelectedRule> candidates(AuditSnapshot snapshot, String tenantId, MethodInfo method) {
        if (snapshot == null || method == null) {
            return Collections.emptyList();
        }
        AuditSnapshot view = view(snapshot, tenantId);
        Map<Long, AuditRule> bestPerItem = new LinkedHashMap<Long, AuditRule>();
        for (AuditRule rule : view.defaultRules()) {
            if (!rule.isEnabled() || rule.getItemId() == null) {
                continue;
            }
            if (rule.getTargetType() != AuditRule.TargetType.METHOD) {
                continue;
            }
            if (!matches(rule, method)) {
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

    private int compareRule(AuditRule a, AuditRule b) {
        int p = Integer.compare(a.getPriority(), b.getPriority());
        if (p != 0) {
            return p;
        }
        String ac = a.getRuleCode() == null ? "" : a.getRuleCode();
        String bc = b.getRuleCode() == null ? "" : b.getRuleCode();
        return ac.compareTo(bc);
    }

    boolean matches(AuditRule rule, MethodInfo method) {
        if (!isBlank(rule.getExcludePattern())
                && (wildcard(rule.getExcludePattern(), method.getClassName())
                || wildcard(rule.getExcludePattern(), method.getMethodName()))) {
            return false;
        }
        if (!isBlank(rule.getClassPattern()) && !wildcard(rule.getClassPattern(), method.getClassName())) {
            return false;
        }
        if (!isBlank(rule.getMethodPattern()) && !wildcard(rule.getMethodPattern(), method.getMethodName())) {
            return false;
        }
        if (!isBlank(rule.getAnnotationPattern())) {
            boolean found = false;
            for (String annotation : method.getAnnotationNames()) {
                if (wildcard(rule.getAnnotationPattern(), annotation)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        List<String> argPatterns = rule.getArgsTypePatterns();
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
        if (!isBlank(rule.getReturnTypePattern()) && !wildcard(rule.getReturnTypePattern(), method.getReturnTypeName())) {
            return false;
        }
        return true;
    }

    private AuditSnapshot view(AuditSnapshot snapshot, String tenantId) {
        String tid = tenantId == null ? "" : tenantId;
        if (cachedSnapshot != snapshot) {
            synchronized (this) {
                if (cachedSnapshot != snapshot) {
                    tenantViews.clear();
                    cachedSnapshot = snapshot;
                }
            }
        }
        AuditSnapshot view = tenantViews.get(tid);
        if (view != null) {
            return view;
        }
        AuditSnapshot computed = snapshot.forTenant(tid);
        AuditSnapshot prior = tenantViews.putIfAbsent(tid, computed);
        return prior != null ? prior : computed;
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    boolean wildcard(String glob, String text) {
        if (glob == null || text == null) {
            return false;
        }
        Pattern pattern = compiled(glob);
        return pattern.matcher(text).matches();
    }

    private Pattern compiled(String glob) {
        Pattern pattern = patternCache.get(glob);
        if (pattern != null) {
            return pattern;
        }
        Pattern created = Pattern.compile(toRegex(glob));
        Pattern prior = patternCache.putIfAbsent(glob, created);
        return prior != null ? prior : created;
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
}
