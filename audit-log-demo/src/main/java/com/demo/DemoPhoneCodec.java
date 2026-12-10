package com.demo;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

/**
 * Demo 用的“可逆编码”，仅用于演示多列联合比较；不是生产加密方案。
 */
final class DemoPhoneCodec {
    private DemoPhoneCodec() { }

    static String newIv() {
        return UUID.randomUUID().toString();
    }

    static String encrypt(String phone, String iv) {
        String raw = iv + "|" + phone;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    static String decrypt(Object cipher) {
        if (cipher == null) {
            return null;
        }
        String value = String.valueOf(cipher);
        try {
            String raw = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
            int index = raw.indexOf('|');
            return index < 0 ? raw : raw.substring(index + 1);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }
}
