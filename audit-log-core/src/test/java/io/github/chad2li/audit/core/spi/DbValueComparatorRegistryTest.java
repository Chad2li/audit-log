package io.github.chad2li.audit.core.spi;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DbValueComparatorRegistryTest {
    private static DbValueComparator comparator() {
        return new DbValueComparator() {
            @Override public Set<String> compare(DbValueContext context) {
                return Collections.emptySet();
            }
        };
    }

    @Test
    void resolvesExactThenTableWildcardThenColumnWildcardThenGlobal() {
        DbValueComparator global = comparator();
        DbValueComparator anyColumn = comparator();
        DbValueComparator tableAny = comparator();
        DbValueComparator exact = comparator();
        DbValueComparatorRegistry registry = new DbValueComparatorRegistry();
        registry.register("*", "*", global);
        registry.register("*", "phone", anyColumn);
        registry.register("t_user", "*", tableAny);
        registry.register("t_user", "phone", exact);

        assertSame(exact, registry.get("t_user", "phone"));
        assertSame(tableAny, registry.get("t_user", "name"));
        assertSame(anyColumn, registry.get("t_order", "phone"));
        assertSame(global, registry.get("t_order", "name"));
    }

    @Test
    void lookupIsCaseInsensitiveAndTrimmed() {
        DbValueComparator comparator = comparator();
        DbValueComparatorRegistry registry = new DbValueComparatorRegistry();
        registry.register(" T_USER ", " PHONE ", comparator);

        assertSame(comparator, registry.get("t_user", "phone"));
        assertSame(comparator, registry.get("T_user", "Phone"));
    }

    @Test
    void missIsCachedButRegisterInvalidatesCache() {
        DbValueComparatorRegistry registry = new DbValueComparatorRegistry();
        assertNull(registry.get("t_user", "phone"));

        DbValueComparator comparator = comparator();
        registry.register("t_user", "phone", comparator);

        assertSame(comparator, registry.get("t_user", "phone"));
    }

    @Test
    void duplicateBindingFailsFast() {
        DbValueComparatorRegistry registry = new DbValueComparatorRegistry();
        registry.register("t_user", "phone", comparator());
        assertThrows(IllegalArgumentException.class,
                () -> registry.register("t_user", "phone", comparator()));
    }

    @Test
    void sameComparatorCanBeRegisteredAgain() {
        DbValueComparator comparator = comparator();
        DbValueComparatorRegistry registry = new DbValueComparatorRegistry();
        registry.register("t_user", "phone", comparator);
        registry.register("T_USER", "PHONE", comparator);

        assertSame(comparator, registry.get("t_user", "phone"));
    }

    @Test
    void registerAllRejectsConflictBeforeWritingAnything() {
        DbValueComparator existing = comparator();
        DbValueComparator incoming = comparator();
        DbValueComparatorRegistry registry = new DbValueComparatorRegistry();
        registry.register("t_user", "phone", existing);

        Map<String, Set<String>> bindings = new LinkedHashMap<String, Set<String>>();
        bindings.put("t_user", Collections.singleton("phone"));
        bindings.put("t_order", Collections.singleton("phone"));
        assertThrows(IllegalArgumentException.class, () -> registry.registerAll(bindings, incoming));

        assertNull(registry.get("t_order", "phone"));
        assertSame(existing, registry.get("t_user", "phone"));
    }

    @Test
    void defaultEqualsHandlesNullAndNumericTypes() {
        assertTrue(DbValueComparators.defaultEquals(null, null));
        assertTrue(!DbValueComparators.defaultEquals(null, "x"));
        assertTrue(DbValueComparators.defaultEquals(1, 1.0));
        assertTrue(DbValueComparators.defaultEquals("1", "1"));
        assertTrue(!DbValueComparators.defaultEquals("1", "2"));
    }

    @Test
    void defaultEqualsComparesBinaryValuesByContent() {
        assertTrue(DbValueComparators.defaultEquals(new byte[]{1, 2}, new byte[]{1, 2}));
        assertTrue(!DbValueComparators.defaultEquals(new byte[]{1, 2}, new byte[]{1, 3}));
        assertTrue(!DbValueComparators.defaultEquals(new byte[]{1}, null));
    }
}
