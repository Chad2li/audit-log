package io.github.chad2li.audit.intercept.mybatis;

import io.github.chad2li.audit.core.model.MethodInfo;
import io.github.chad2li.audit.core.spi.DbChangeSource;
import io.github.chad2li.audit.core.spi.DbChanges;

import java.util.Set;

public class MybatisDbChangeSource implements DbChangeSource {
    @Override
    public boolean supports(MethodInfo method) {
        return true;
    }

    @Override
    public void begin(MethodInfo method, Set<String> tables) {
        DbChangeScope.begin(tables);
    }

    @Override
    public DbChanges drain(MethodInfo method) {
        return DbChangeScope.drain();
    }
}
