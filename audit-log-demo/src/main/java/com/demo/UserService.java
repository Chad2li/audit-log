package com.demo;

import io.github.chad2li.audit.config.annotation.AuditLog;
import org.springframework.stereotype.Service;

@Service
public class UserService {
    private final UserMapper userMapper;

    public UserService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @AuditLog(
            itemCode = "user.update",
            module = "user",
            title = "'更新用户'",
            content = "'用户：' + #args[1]",
            collect = "{\"user.name\":\"#args[1]\",\"dbLog\":{\"t_user\":{"
                    + "\"includeColumns\":[\"id\",\"name\",\"phone\"],"
                    + "\"maskColumns\":{\"phone\":\"PHONE\"},\"maxRows\":100}}}")
    public void updateName(Long id, String name) {
        userMapper.updateName(id, name);
    }

    @AuditLog(
            itemCode = "user.create",
            module = "user",
            title = "'创建用户'",
            content = "'用户：' + #args[1]",
            collect = "{\"user.name\":\"#args[1]\",\"dbLog\":{\"t_user\":{"
                    + "\"includeColumns\":[\"id\",\"name\",\"phone\"],"
                    + "\"maskColumns\":{\"phone\":\"PHONE\"}}}}")
    public void create(Long id, String name, String phone) {
        userMapper.insert(id, name, phone);
    }

    @AuditLog(
            itemCode = "user.delete",
            module = "user",
            title = "'删除用户'",
            collect = "{\"dbLog\":{\"t_user\":{\"includeColumns\":[\"id\",\"name\",\"phone\"],"
                    + "\"maskColumns\":{\"phone\":\"PHONE\"}}}}")
    public void delete(Long id) {
        userMapper.delete(id);
    }

    @AuditLog(
            itemCode = "user.reencrypt",
            module = "user",
            title = "'重加密手机号'",
            content = "'用户：' + #args[0]",
            collect = "{\"dbLog\":{\"t_user\":{"
                    + "\"includeColumns\":[\"id\",\"phone_cipher\",\"phone_iv\"],"
                    + "\"ignoreColumns\":[\"phone_iv\"],\"maxRows\":100}}}")
    public void reencryptPhone(Long id, String phone) {
        String iv = DemoPhoneCodec.newIv();
        userMapper.updatePhoneCipher(id, DemoPhoneCodec.encrypt(phone, iv), iv);
    }

    public java.util.Map<String, Object> find(Long id) {
        return userMapper.findById(id);
    }
}
