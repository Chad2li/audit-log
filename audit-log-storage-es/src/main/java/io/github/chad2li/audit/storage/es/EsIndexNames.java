package io.github.chad2li.audit.storage.es;

import java.util.regex.Pattern;

/** ES 索引名、租户标识与租户边界的通用校验。 */
public final class EsIndexNames {
    private static final Pattern INDEX_NAME = Pattern.compile("^[a-z0-9][a-z0-9._-]*$");
    private static final Pattern INDEX_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9._*-]*$");
    private static final Pattern LITERAL_CONTENT = Pattern.compile("^[a-z0-9._-]+$");
    private static final String BOUNDARY_CHARS = "-_.";

    private EsIndexNames() {
    }

    /** 校验 ES 索引名：小写、1..255、以字母数字开头、非 {@code .}/{@code ..}。 */
    public static boolean isValidIndexName(String name) {
        return name != null
                && !name.isEmpty()
                && name.length() <= 255
                && !".".equals(name)
                && !"..".equals(name)
                && INDEX_NAME.matcher(name).matches();
    }

    /** 校验索引名或通配模式（可含 {@code *}），用于模板匹配、清理与管理员路径。 */
    public static boolean isValidPattern(String pattern) {
        return pattern != null
                && !pattern.isEmpty()
                && pattern.length() <= 255
                && !".".equals(pattern)
                && !"..".equals(pattern)
                && INDEX_PATTERN.matcher(pattern).matches();
    }

    /** 校验非空租户标识字符集。 */
    public static boolean isValidTenantId(String tenantId) {
        return tenantId != null && INDEX_NAME.matcher(tenantId).matches();
    }

    /** 校验模板中的字面量字符合法（不含花括号）。 */
    static boolean isValidLiteral(String literal) {
        return literal != null && LITERAL_CONTENT.matcher(literal).matches();
    }

    /**
     * 判断 name 中是否存在一处 tenant 子串，其前后（若存在）均为 {@code -_./} 或名称边界。
     */
    public static boolean containsTenantBoundary(String name, String tenantId) {
        if (tenantId == null || tenantId.isEmpty()) {
            return true;
        }
        if (name == null) {
            return false;
        }
        int from = 0;
        while (true) {
            int idx = name.indexOf(tenantId, from);
            if (idx < 0) {
                return false;
            }
            boolean beforeOk = idx == 0 || BOUNDARY_CHARS.indexOf(name.charAt(idx - 1)) >= 0;
            int end = idx + tenantId.length();
            boolean afterOk = end == name.length() || BOUNDARY_CHARS.indexOf(name.charAt(end)) >= 0;
            if (beforeOk && afterOk) {
                return true;
            }
            from = idx + 1;
        }
    }
}
