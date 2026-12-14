package com.demo;

import org.springframework.stereotype.Service;

/**
 * 纯 DB 拦截示例：业务方法不声明任何审计注解，变更由配置表里的 DB 规则按表采集。
 */
@Service
public class UserService {
    private final UserMapper userMapper;

    public UserService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    public void updateName(Long id, String name) {
        userMapper.updateName(id, name);
    }

    public void create(Long id, String name, String phone) {
        userMapper.insert(id, name, phone);
    }

    public void delete(Long id) {
        userMapper.delete(id);
    }

    public void reencryptPhone(Long id, String phone) {
        String iv = DemoPhoneCodec.newIv();
        userMapper.updatePhoneCipher(id, DemoPhoneCodec.encrypt(phone, iv), iv);
    }

    public java.util.Map<String, Object> find(Long id) {
        return userMapper.findById(id);
    }
}
