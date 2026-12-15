package io.github.chad2li.audit.core.model;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class MethodInfo {
    private static final int MAX_CACHE_SIZE = 4096;
    private static final ConcurrentMap<MethodKey, MethodInfo> CACHE =
            new ConcurrentHashMap<MethodKey, MethodInfo>();

    private String className;
    private String methodName;
    private List<String> parameterTypeNames = new ArrayList<String>();
    private String returnTypeName;
    private Set<String> annotationNames = new HashSet<String>();

    public static MethodInfo of(Method method) {
        return of(method == null ? null : method.getDeclaringClass(), method);
    }

    public static MethodInfo of(Class<?> type, Method method) {
        Class<?> effectiveType = type == null ? method.getDeclaringClass() : type;
        MethodKey key = new MethodKey(effectiveType.getName(), method);
        MethodInfo cached = CACHE.get(key);
        if (cached == null) {
            MethodInfo info = new MethodInfo();
            info.className = effectiveType.getName();
            info.methodName = method.getName();
            for (Class<?> p : method.getParameterTypes()) {
                info.parameterTypeNames.add(p.getName());
            }
            info.returnTypeName = method.getReturnType().getName();
            for (Annotation a : method.getAnnotations()) {
                info.annotationNames.add(a.annotationType().getName());
            }
            if (CACHE.size() >= MAX_CACHE_SIZE) {
                CACHE.clear();
            }
            MethodInfo existing = CACHE.putIfAbsent(key, info);
            cached = existing == null ? info : existing;
        }
        return cached.copy();
    }

    private MethodInfo copy() {
        MethodInfo copy = new MethodInfo();
        copy.className = className;
        copy.methodName = methodName;
        copy.parameterTypeNames = new ArrayList<String>(parameterTypeNames);
        copy.returnTypeName = returnTypeName;
        copy.annotationNames = new HashSet<String>(annotationNames);
        return copy;
    }

    private static final class MethodKey {
        private final String className;
        private final Method method;

        private MethodKey(String className, Method method) {
            this.className = className;
            this.method = method;
        }

        @Override public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof MethodKey)) {
                return false;
            }
            MethodKey that = (MethodKey) other;
            return className.equals(that.className) && method.equals(that.method);
        }

        @Override public int hashCode() {
            return 31 * className.hashCode() + method.hashCode();
        }
    }

    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }
    public String getMethodName() { return methodName; }
    public void setMethodName(String methodName) { this.methodName = methodName; }
    public List<String> getParameterTypeNames() { return parameterTypeNames; }
    public void setParameterTypeNames(List<String> parameterTypeNames) { this.parameterTypeNames = parameterTypeNames == null ? new ArrayList<String>() : parameterTypeNames; }
    public String getReturnTypeName() { return returnTypeName; }
    public void setReturnTypeName(String returnTypeName) { this.returnTypeName = returnTypeName; }
    public Set<String> getAnnotationNames() { return annotationNames; }
    public void setAnnotationNames(Set<String> annotationNames) { this.annotationNames = annotationNames == null ? new HashSet<String>() : annotationNames; }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof MethodInfo)) {
            return false;
        }
        MethodInfo that = (MethodInfo) other;
        return eq(className, that.className)
                && eq(methodName, that.methodName)
                && eq(returnTypeName, that.returnTypeName)
                && eq(parameterTypeNames, that.parameterTypeNames)
                && eq(annotationNames, that.annotationNames);
    }

    @Override
    public int hashCode() {
        int result = className == null ? 0 : className.hashCode();
        result = 31 * result + (methodName == null ? 0 : methodName.hashCode());
        result = 31 * result + (returnTypeName == null ? 0 : returnTypeName.hashCode());
        result = 31 * result + (parameterTypeNames == null ? 0 : parameterTypeNames.hashCode());
        result = 31 * result + (annotationNames == null ? 0 : annotationNames.hashCode());
        return result;
    }

    private static boolean eq(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }
}
