package io.github.chad2li.audit.core.aop;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditPackagesTest {
    @Test
    void matchesPackageBoundaryAndSubpackages() {
        assertTrue(AuditPackages.matches("com.demo.UserService", "com.demo"));
        assertTrue(AuditPackages.matches("com.demo.service.UserService", "com.demo"));
        assertFalse(AuditPackages.matches("com.demox.UserService", "com.demo"));
    }

    @Test
    void parseTrimsDeduplicatesAndTrailingDots() {
        assertEquals(Arrays.asList("com.demo", "com.other"),
                AuditPackages.parse(" com.demo., com.other ,com.demo, "));
        assertTrue(AuditPackages.parse(" ").isEmpty());
    }

    @Test
    void aspectJExpressionCoversDirectAndNestedTypes() {
        String expression = AuditPackages.aspectJExpression("com.demo, com.other");
        assertEquals("execution(* com.demo..*.*(..)) || execution(* com.other..*.*(..))", expression);
    }

    @Test
    void ownPackageRecognized() {
        assertTrue(AuditPackages.isOwnPackage("io.github.chad2li.audit.core.model.AuditEvent"));
        assertFalse(AuditPackages.isOwnPackage("com.demo.UserService"));
    }
}
