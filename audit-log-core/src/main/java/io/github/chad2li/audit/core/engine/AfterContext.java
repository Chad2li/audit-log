package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.MethodInfo;

import java.util.Map;

public class AfterContext {
    private Object result;
    private Throwable error;
    private Map<String, Object> contentJson;
    private AuditSubject subject = new AuditSubject();
    private MethodInfo method;

    public Object getResult() { return result; }
    public void setResult(Object result) { this.result = result; }
    public Throwable getError() { return error; }
    public void setError(Throwable error) { this.error = error; }
    public Map<String, Object> getContentJson() { return contentJson; }
    public void setContentJson(Map<String, Object> contentJson) { this.contentJson = contentJson; }
    public AuditSubject getSubject() { return subject; }
    public void setSubject(AuditSubject subject) { this.subject = subject == null ? new AuditSubject() : subject; }
    public MethodInfo getMethod() { return method; }
    public void setMethod(MethodInfo method) { this.method = method; }
}
