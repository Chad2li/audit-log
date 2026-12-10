package io.github.chad2li.audit.core.spi;

import java.math.BigDecimal;
import java.util.Arrays;

public final class DbValueComparators {
    private DbValueComparators() { }

    public static boolean defaultEquals(Object a, Object b) {
        if (a == null) {
            return b == null;
        }
        if (a instanceof byte[] && b instanceof byte[]) {
            return Arrays.equals((byte[]) a, (byte[]) b);
        }
        if (a instanceof Number && b instanceof Number) {
            return new BigDecimal(String.valueOf(a)).compareTo(new BigDecimal(String.valueOf(b))) == 0;
        }
        return a.equals(b);
    }
}
