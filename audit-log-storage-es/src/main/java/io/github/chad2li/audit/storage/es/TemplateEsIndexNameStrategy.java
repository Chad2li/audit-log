package io.github.chad2li.audit.storage.es;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 基于 {@code audit.es.index} 模板的索引名策略。支持日期占位符与租户自动注入。
 */
public final class TemplateEsIndexNameStrategy implements EsIndexNameStrategy {
    private static final String[] TOKENS = {"yyyy", "yy", "MM", "dd", "HH", "mm", "ss", "Q", "q"};

    private final String configuredIndex;
    private final boolean dynamic;
    private final String prefix;
    private final char separator;
    private final String baseName;
    private final List<Part> parts;

    public TemplateEsIndexNameStrategy(EsAuditProperties properties) {
        this(properties == null ? null : properties.getIndex());
    }

    public TemplateEsIndexNameStrategy(String configuredIndex) {
        if (configuredIndex == null || configuredIndex.isEmpty()) {
            throw new IllegalArgumentException("elasticsearch index must not be empty");
        }
        this.configuredIndex = configuredIndex;
        if (configuredIndex.indexOf('{') < 0 && configuredIndex.indexOf('}') < 0) {
            if (!EsIndexNames.isValidIndexName(configuredIndex)) {
                throw new IllegalArgumentException("invalid elasticsearch index name: " + configuredIndex);
            }
            this.dynamic = false;
            this.prefix = configuredIndex;
            this.separator = '-';
            this.baseName = configuredIndex;
            this.parts = new ArrayList<Part>();
            return;
        }
        this.dynamic = true;
        int firstBrace = configuredIndex.indexOf('{');
        if (firstBrace <= 0) {
            throw new IllegalArgumentException("dynamic index template must start with a literal prefix: "
                    + configuredIndex);
        }
        String rawPrefix = configuredIndex.substring(0, firstBrace);
        char last = rawPrefix.charAt(rawPrefix.length() - 1);
        if (last != '-' && last != '_' && last != '.') {
            throw new IllegalArgumentException("dynamic index template prefix must end with -/_/. : "
                    + configuredIndex);
        }
        String base = rawPrefix.substring(0, rawPrefix.length() - 1);
        if (base.isEmpty() || !EsIndexNames.isValidIndexName(base)
                || !EsIndexNames.isValidLiteral(rawPrefix)) {
            throw new IllegalArgumentException("invalid elasticsearch index prefix: " + rawPrefix);
        }
        this.prefix = rawPrefix;
        this.separator = last;
        this.baseName = base;
        this.parts = parseParts(configuredIndex, firstBrace);
    }

    private static List<Part> parseParts(String template, int firstBrace) {
        List<Part> parts = new ArrayList<Part>();
        String prefix = template.substring(0, firstBrace);
        if (!EsIndexNames.isValidLiteral(prefix)) {
            throw new IllegalArgumentException("invalid characters in index template: " + template);
        }
        StringBuilder literal = new StringBuilder();
        int i = firstBrace;
        while (i < template.length()) {
            char c = template.charAt(i);
            if (c == '{') {
                if (literal.length() > 0) {
                    parts.add(Part.literal(literal.toString()));
                    literal.setLength(0);
                }
                int close = template.indexOf('}', i + 1);
                if (close < 0) {
                    throw new IllegalArgumentException("unclosed { in index template: " + template);
                }
                String body = template.substring(i + 1, close);
                if (body.isEmpty()) {
                    throw new IllegalArgumentException("empty placeholder in index template: " + template);
                }
                for (String token : tokenize(body, template)) {
                    parts.add(Part.token(token));
                }
                i = close + 1;
            } else if (c == '}') {
                throw new IllegalArgumentException("unexpected } in index template: " + template);
            } else {
                if (!EsIndexNames.isValidLiteral(String.valueOf(c))) {
                    throw new IllegalArgumentException("invalid character '" + c + "' in index template: "
                            + template);
                }
                literal.append(c);
                i++;
            }
        }
        if (literal.length() > 0) {
            parts.add(Part.literal(literal.toString()));
        }
        boolean hasDateToken = false;
        for (Part part : parts) {
            if (!part.literal) {
                hasDateToken = true;
                break;
            }
        }
        if (!hasDateToken) {
            throw new IllegalArgumentException("dynamic index template has no date token: " + template);
        }
        return parts;
    }

    private static List<String> tokenize(String body, String template) {
        List<String> tokens = new ArrayList<String>();
        int i = 0;
        while (i < body.length()) {
            String matched = null;
            for (String token : TOKENS) {
                if (body.startsWith(token, i)) {
                    matched = token;
                    break;
                }
            }
            if (matched == null) {
                throw new IllegalArgumentException("unknown token at '" + body.substring(i)
                        + "' in index template: " + template);
            }
            tokens.add(matched);
            i += matched.length();
        }
        return tokens;
    }

    @Override
    public String resolve(EsIndexNameContext context) {
        if (context == null) {
            throw new IllegalArgumentException("index name context must not be null");
        }
        String tenantId = context.getTenantId() == null ? "" : context.getTenantId();
        validateTenant(tenantId);
        String name;
        if (!dynamic) {
            name = tenantId.isEmpty() ? configuredIndex : configuredIndex + "-" + tenantId;
        } else {
            String tail = renderTail(context.getCreatedAtEpochMillis());
            name = tenantId.isEmpty()
                    ? prefix + tail
                    : prefix + tenantId + separator + tail;
        }
        if (!EsIndexNames.isValidIndexName(name)) {
            throw new IllegalArgumentException("invalid elasticsearch index name: " + name);
        }
        return name;
    }

    private String renderTail(long epochMillis) {
        LocalDateTime time = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis),
                ZoneId.systemDefault());
        StringBuilder out = new StringBuilder();
        for (Part part : parts) {
            if (part.literal) {
                out.append(part.text);
                continue;
            }
            String token = part.text;
            if ("yyyy".equals(token)) {
                out.append(time.format(DateTimeFormatter.ofPattern("yyyy")));
            } else if ("yy".equals(token)) {
                out.append(time.format(DateTimeFormatter.ofPattern("yy")));
            } else if ("MM".equals(token)) {
                out.append(time.format(DateTimeFormatter.ofPattern("MM")));
            } else if ("dd".equals(token)) {
                out.append(time.format(DateTimeFormatter.ofPattern("dd")));
            } else if ("HH".equals(token)) {
                out.append(time.format(DateTimeFormatter.ofPattern("HH")));
            } else if ("mm".equals(token)) {
                out.append(time.format(DateTimeFormatter.ofPattern("mm")));
            } else if ("ss".equals(token)) {
                out.append(time.format(DateTimeFormatter.ofPattern("ss")));
            } else if ("Q".equals(token)) {
                out.append('q').append((time.getMonthValue() - 1) / 3 + 1);
            } else if ("q".equals(token)) {
                out.append((time.getMonthValue() - 1) / 3 + 1);
            } else {
                throw new IllegalArgumentException("unknown index template token: " + token);
            }
        }
        return out.toString();
    }

    private static void validateTenant(String tenantId) {
        if (!tenantId.isEmpty() && !EsIndexNames.isValidTenantId(tenantId)) {
            throw new IllegalArgumentException("invalid tenant id for elasticsearch index: " + tenantId);
        }
    }

    @Override
    public boolean dynamic() {
        return dynamic;
    }

    @Override
    public String baseName() {
        return baseName;
    }

    @Override
    public String indexPattern() {
        return dynamic ? prefix + "*" : null;
    }

    @Override
    public String aliasOf(EsIndexNameContext context, String resolvedIndex) {
        if (!dynamic) {
            return null;
        }
        String tenantId = context == null || context.getTenantId() == null ? "" : context.getTenantId();
        validateTenant(tenantId);
        String alias = baseName + "--" + tenantId;
        if (!EsIndexNames.isValidIndexName(alias)) {
            throw new IllegalArgumentException("invalid elasticsearch alias name: " + alias);
        }
        return alias;
    }

    private static final class Part {
        final boolean literal;
        final String text;

        private Part(boolean literal, String text) {
            this.literal = literal;
            this.text = text;
        }

        static Part literal(String text) {
            return new Part(true, text);
        }

        static Part token(String token) {
            return new Part(false, token);
        }
    }
}
