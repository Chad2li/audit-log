package com.demo;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Map;

@Mapper
public interface UserMapper {
    @Insert("INSERT INTO t_user(id, name, phone) VALUES (#{id}, #{name}, #{phone})")
    int insert(@Param("id") Long id, @Param("name") String name, @Param("phone") String phone);

    @Update("UPDATE t_user SET name = #{name} WHERE id = #{id}")
    int updateName(@Param("id") Long id, @Param("name") String name);

    @Update("UPDATE t_user SET phone_cipher = #{cipher}, phone_iv = #{iv} WHERE id = #{id}")
    int updatePhoneCipher(@Param("id") Long id, @Param("cipher") String cipher, @Param("iv") String iv);

    @Delete("DELETE FROM t_user WHERE id = #{id}")
    int delete(@Param("id") Long id);

    @Select("SELECT * FROM t_user WHERE id = #{id}")
    Map<String, Object> findById(@Param("id") Long id);
}
