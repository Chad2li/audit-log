package io.github.chad2li.audit.core.snapshot;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 快照内容哈希：用于稳定 revision 与刷新时的复用判断。
 */
public final class ContentHash {
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private ContentHash() {
    }

    /** 内容不同则 hash 不同；用于判断快照能否整体复用。 */
    public static String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(content.getBytes(UTF_8));
            char[] chars = new char[bytes.length * 2];
            for (int i = 0; i < bytes.length; i++) {
                int value = bytes[i] & 0xFF;
                chars[i * 2] = HEX[value >>> 4];
                chars[i * 2 + 1] = HEX[value & 0x0F];
            }
            return new String(chars);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** 取 hash 前 64 位作为 long revision。 */
    public static long revision(String content) {
        String hash = sha256(content);
        return Long.parseUnsignedLong(hash.substring(0, 16), 16);
    }
}
