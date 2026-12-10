package io.github.chad2li.audit.core.spi;

/**
 * 业务自定义的列值比较器，用于加密列（随机盐/随机 IV，同一明文每次密文不同）等场景。
 * 返回 true 表示该列发生变更。
 */
public interface DbValueComparator {
    boolean changed(String table, String column, Object original, Object updated);
}
