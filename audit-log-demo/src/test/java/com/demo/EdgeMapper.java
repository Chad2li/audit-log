package com.demo;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/** 真实 MySQL 边缘场景验证专用 Mapper，仅在测试 classpath 中存在。 */
@Mapper
public interface EdgeMapper {
    @Insert("INSERT INTO t_user(id, name, phone) VALUES (#{req.id}, #{req.name}, #{req.phone})")
    int insertNested(@Param("req") EdgeUserForm req);

    @Update("UPDATE t_user SET name = #{req.name} WHERE id = #{req.id}")
    int updateNested(@Param("req") EdgeUserForm req);

    @Update("UPDATE t_user u SET name = #{name} WHERE u.id = #{id}")
    int updateWithAlias(@Param("id") Long id, @Param("name") String name);

    @Update("UPDATE t_user SET id = #{newId} WHERE id = #{oldId}")
    int updateId(@Param("oldId") Long oldId, @Param("newId") Long newId);

    @Update("UPDATE t_user SET name = #{name} WHERE name = #{whereName}")
    int updateWhereName(@Param("whereName") String whereName, @Param("name") String name);

    @Delete("DELETE FROM t_user WHERE name = #{name}")
    int deleteByName(@Param("name") String name);

    @Insert("INSERT IGNORE INTO t_user(id, name, phone) VALUES (#{id}, #{name}, #{phone})")
    int insertIgnore(@Param("id") Long id, @Param("name") String name, @Param("phone") String phone);

    @Insert("<script>INSERT IGNORE INTO t_user(id, name, phone) VALUES "
            + "<foreach collection='list' item='u' separator=','>"
            + "(#{u.id}, #{u.name}, #{u.phone})</foreach></script>")
    int insertIgnoreBatch(@Param("list") List<Map<String, Object>> users);
}
