package io.github.chad2li.audit.config.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AuditLog {
    String itemCode();
    String module() default "";
    String title() default "";
    String content() default "";
    String collect() default "{}";
    /** 执行后条件 SpEL，变量 #args/#result/#error/#ctx/#method */
    String condition() default "";
    int itemPriority() default 100;
    int priority() default 100;
}
