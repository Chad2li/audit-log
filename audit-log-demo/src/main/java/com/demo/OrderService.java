package com.demo;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 纯 DB 拦截示例：规则通过 application.yml 的 audit.table-rules 声明，不依赖配置表。
 */
@Service
public class OrderService {
    private final OrderMapper orderMapper;

    public OrderService(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    public void create(Long id, String orderNo, BigDecimal amount, String status) {
        orderMapper.insert(id, orderNo, amount, status);
    }

    public void updateStatus(Long id, String status) {
        orderMapper.updateStatus(id, status);
    }

    public void updateAllStatus(String status) {
        orderMapper.updateAllStatus(status);
    }

    public void delete(Long id) {
        orderMapper.delete(id);
    }

    public java.util.Map<String, Object> find(Long id) {
        return orderMapper.findById(id);
    }
}
