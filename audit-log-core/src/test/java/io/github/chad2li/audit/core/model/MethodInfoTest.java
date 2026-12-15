package io.github.chad2li.audit.core.model;

import org.junit.jupiter.api.Test;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MethodInfoTest {
    @Retention(RetentionPolicy.RUNTIME)
    @interface Marker {
    }

    static class Sample {
        @Marker
        public String hello(int count, String name) {
            return name;
        }
    }

    @Test
    void reflectsMethodMetadataAcrossInheritedView() throws Exception {
        Method method = Sample.class.getMethod("hello", int.class, String.class);

        MethodInfo info = MethodInfo.of(SubSample.class, method);

        assertEquals(SubSample.class.getName(), info.getClassName());
        assertEquals("hello", info.getMethodName());
        assertEquals("java.lang.String", info.getReturnTypeName());
        assertEquals(2, info.getParameterTypeNames().size());
        assertTrue(info.getAnnotationNames().contains(Marker.class.getName()));
    }

    @Test
    void returnedInstanceIsDefensiveCopy() throws Exception {
        Method method = Sample.class.getMethod("hello", int.class, String.class);
        MethodInfo first = MethodInfo.of(Sample.class, method);
        first.setMethodName("mutated");

        MethodInfo second = MethodInfo.of(Sample.class, method);

        assertNotSame(first, second);
        assertEquals("hello", second.getMethodName());
    }

    static class SubSample extends Sample {
    }
}
