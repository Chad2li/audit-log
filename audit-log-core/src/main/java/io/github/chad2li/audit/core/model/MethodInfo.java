package io.github.chad2li.audit.core.model;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MethodInfo {
    private String className;
    private String methodName;
    private List<String> parameterTypeNames = new ArrayList<String>();
    private String returnTypeName;
    private Set<String> annotationNames = new HashSet<String>();

    public static MethodInfo of(Class<?> type, Method method) {
        MethodInfo info = new MethodInfo();
        info.className = type == null ? method.getDeclaringClass().getName() : type.getName();
        info.methodName = method.getName();
        for (Class<?> p : method.getParameterTypes()) {
            info.parameterTypeNames.add(p.getName());
        }
        info.returnTypeName = method.getReturnType().getName();
        for (Annotation a : method.getAnnotations()) {
            info.annotationNames.add(a.annotationType().getName());
        }
        return info;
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
}
