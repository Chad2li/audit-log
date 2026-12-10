package io.github.chad2li.audit.core.spel;

public class FnFunctions {
    public long now() {
        return System.currentTimeMillis();
    }

    public String mask(String type, Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        if (text.length() <= 4) {
            return "****";
        }
        if ("PHONE".equalsIgnoreCase(type) && text.length() >= 7) {
            return text.substring(0, 3) + "****" + text.substring(text.length() - 4);
        }
        return text.substring(0, Math.min(3, text.length())) + "****";
    }
}
