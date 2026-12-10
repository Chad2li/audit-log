package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.MethodInfo;

import java.util.Map;

public class RenderContext {
    private Map<String, Object> collect;
    private AuditSubject subject = new AuditSubject();
    private Object[] args = new Object[0];
    private Object result;
    private MethodInfo method;

    public Map<String, Object> getCollect() { return collect; }
    public void setCollect(Map<String, Object> collect) { this.collect = collect; }
    public AuditSubject getSubject() { return subject; }
    public void setSubject(AuditSubject subject) { this.subject = subject == null ? new AuditSubject() : subject; }
    public Object[] getArgs() { return args; }
    public void setArgs(Object[] args) { this.args = args == null ? new Object[0] : args; }
    public Object getResult() { return result; }
    public void setResult(Object result) { this.result = result; }
    public MethodInfo getMethod() { return method; }
    public void setMethod(MethodInfo method) { this.method = method; }
}
