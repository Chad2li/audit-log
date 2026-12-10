package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.MethodInfo;

public class BeforeContext {
    private Object[] args = new Object[0];
    private AuditSubject subject = new AuditSubject();
    private MethodInfo method;

    public Object[] getArgs() { return args; }
    public void setArgs(Object[] args) { this.args = args == null ? new Object[0] : args; }
    public AuditSubject getSubject() { return subject; }
    public void setSubject(AuditSubject subject) { this.subject = subject == null ? new AuditSubject() : subject; }
    public MethodInfo getMethod() { return method; }
    public void setMethod(MethodInfo method) { this.method = method; }
}
