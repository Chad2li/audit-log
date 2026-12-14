package com.demo;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.Map;

@Mapper
public interface OrderMapper {
    @Insert("INSERT INTO t_order(id, order_no, amount, status) VALUES (#{id}, #{orderNo}, #{amount}, #{status})")
    int insert(@Param("id") Long id, @Param("orderNo") String orderNo,
               @Param("amount") BigDecimal amount, @Param("status") String status);

    @Update("UPDATE t_order SET status = #{status} WHERE id = #{id}")
    int updateStatus(@Param("id") Long id, @Param("status") String status);

    @Update("UPDATE t_order SET status = #{status}")
    int updateAllStatus(@Param("status") String status);

    @Delete("DELETE FROM t_order WHERE id = #{id}")
    int delete(@Param("id") Long id);

    @Select("SELECT * FROM t_order WHERE id = #{id}")
    Map<String, Object> findById(@Param("id") Long id);
}
