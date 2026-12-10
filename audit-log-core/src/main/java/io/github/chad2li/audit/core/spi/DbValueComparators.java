package io.github.chad2li.audit.core.spi;

import java.math.BigDecimal;

public final class DbValueComparators {
    private DbValueComparators() { }

    public static boolean defaultEquals(Object a, Object b) {
        if (a == null) {
            return b == null;
        }
        if (a instanceof Number && b instanceof Number) {
            return new BigDecimal(String.valueOf(a)).compareTo(new BigDecimal(String.valueOf(b))) == 0;
        }
        return a.equals(b);
    }
}
