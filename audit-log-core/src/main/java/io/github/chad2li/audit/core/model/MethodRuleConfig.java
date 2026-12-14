package io.github.chad2li.audit.core.model;

import java.util.ArrayList;
import java.util.List;

/** METHOD 规则 condition_json 的解析结果。 */
public class MethodRuleConfig {
    private String classPattern;
    private String methodPattern;
    private String annotationPattern;
    private List<String> argsTypePatterns = new ArrayList<String>();
    private String returnTypePattern;
    private String excludePattern;
    private String condition;

    public String getClassPattern() { return classPattern; }
    public void setClassPattern(String classPattern) { this.classPattern = classPattern; }
    public String getMethodPattern() { return methodPattern; }
    public void setMethodPattern(String methodPattern) { this.methodPattern = methodPattern; }
    public String getAnnotationPattern() { return annotationPattern; }
    public void setAnnotationPattern(String annotationPattern) { this.annotationPattern = annotationPattern; }
    public List<String> getArgsTypePatterns() { return argsTypePatterns; }
    public void setArgsTypePatterns(List<String> argsTypePatterns) {
        this.argsTypePatterns = argsTypePatterns == null ? new ArrayList<String>() : argsTypePatterns;
    }
    public String getReturnTypePattern() { return returnTypePattern; }
    public void setReturnTypePattern(String returnTypePattern) { this.returnTypePattern = returnTypePattern; }
    public String getExcludePattern() { return excludePattern; }
    public void setExcludePattern(String excludePattern) { this.excludePattern = excludePattern; }
    public String getCondition() { return condition; }
    public void setCondition(String condition) { this.condition = condition; }
}
