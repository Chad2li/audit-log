package io.github.chad2li.audit.core.aop;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * base-packages 解析与包边界匹配的唯一实现，供注解扫描与 AOP 切点共用。
 */
public final class AuditPackages {
    private static final String OWN_PACKAGE = "io.github.chad2li.audit.";

    private AuditPackages() {
    }

    public static List<String> parse(String basePackages) {
        if (basePackages == null || basePackages.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<String> packages = new ArrayList<String>();
        for (String part : basePackages.split(",")) {
            String pkg = normalize(part);
            if (!pkg.isEmpty() && !packages.contains(pkg)) {
                packages.add(pkg);
            }
        }
        return packages;
    }

    /** 类名是否位于给定基础包或其子包内（按包边界，不做字符串前缀误匹配）。 */
    public static boolean matches(String className, String basePackages) {
        if (className == null) {
            return false;
        }
        for (String pkg : parse(basePackages)) {
            if (inPackage(className, pkg)) {
                return true;
            }
        }
        return false;
    }

    public static boolean matches(String className, List<String> packages) {
        if (className == null || packages == null) {
            return false;
        }
        for (String pkg : packages) {
            if (inPackage(className, normalize(pkg))) {
                return true;
            }
        }
        return false;
    }

    public static boolean isOwnPackage(String className) {
        return className != null && className.startsWith(OWN_PACKAGE);
    }

    /** 生成与 {@link #matches} 边界语义一致的 AspectJ 切点表达式。 */
    public static String aspectJExpression(String basePackages) {
        List<String> packages = parse(basePackages);
        if (packages.isEmpty()) {
            throw new IllegalArgumentException("audit base packages must not be empty");
        }
        StringBuilder expression = new StringBuilder();
        for (String pkg : packages) {
            if (expression.length() > 0) {
                expression.append(" || ");
            }
            // AspectJ 的 .. 允许零层或多层子包，同时覆盖 pkg 直属类与子包类
            expression.append("execution(* ").append(pkg).append("..*.*(..))");
        }
        return expression.toString();
    }

    private static boolean inPackage(String className, String pkg) {
        if (pkg.isEmpty()) {
            return false;
        }
        return className.startsWith(pkg + ".");
    }

    private static String normalize(String pkg) {
        if (pkg == null) {
            return "";
        }
        String value = pkg.trim();
        while (value.endsWith(".")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}
