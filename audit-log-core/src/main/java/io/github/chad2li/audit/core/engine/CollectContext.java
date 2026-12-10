package io.github.chad2li.audit.core.engine;

import io.github.chad2li.audit.core.model.AuditSubject;
import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.spi.DbChanges;

public class CollectContext {
    private Object[] args = new Object[0];
    private Object result;
    private Throwable error;
    private AuditSubject subject = new AuditSubject();
    private DbChanges dbChanges = new DbChanges();
    private MethodInfo method;

    public Object[] getArgs() { return args; }
    public void setArgs(Object[] args) { this.args = args == null ? new Object[0] : args; }
    public Object getResult() { return result; }
    public void setResult(Object result) { this.result = result; }
    public Throwable getError() { return error; }
    public void setError(Throwable error) { this.error = error; }
    public AuditSubject getSubject() { return subject; }
    public void setSubject(AuditSubject subject) { this.subject = subject == null ? new AuditSubject() : subject; }
    public DbChanges getDbChanges() { return dbChanges; }
    public void setDbChanges(DbChanges dbChanges) { this.dbChanges = dbChanges == null ? new DbChanges() : dbChanges; }
    public MethodInfo getMethod() { return method; }
    public void setMethod(MethodInfo method) { this.method = method; }
}
