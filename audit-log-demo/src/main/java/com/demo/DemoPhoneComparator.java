package com.demo;

import io.github.chad2li.audit.core.spi.DbColumnComparator;
import io.github.chad2li.audit.core.spi.DbValueContext;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 示例比较器：密文每次随机变化，但解密后手机号相同则视为未变更。
 *
 * <p>同时注册 phone_cipher 与 phone_iv，避免 IV 列被默认按字节比较而误报。
 * 返回集合只包含业务希望留痕的 phone_cipher。</p>
 */
@Component
public class DemoPhoneComparator implements DbColumnComparator {
    @Override
    public Map<String, Set<String>> bindings() {
        Map<String, Set<String>> bindings = new LinkedHashMap<String, Set<String>>();
        bindings.put("t_user", new java.util.LinkedHashSet<String>(
                Arrays.asList("phone_cipher", "phone_iv")));
        return bindings;
    }

    @Override
    public Set<String> compare(DbValueContext context) {
        String before = DemoPhoneCodec.decrypt(context.getOriginalValue("phone_cipher"));
        String after = DemoPhoneCodec.decrypt(context.getUpdatedValue("phone_cipher"));
        if (Objects.equals(before, after)) {
            return Collections.emptySet();
        }
        return Collections.singleton("phone_cipher");
    }
}
