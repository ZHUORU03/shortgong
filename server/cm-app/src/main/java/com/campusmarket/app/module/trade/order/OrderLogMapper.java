package com.campusmarket.app.module.trade.order;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 订单状态日志读写。
 *
 * <p>读的时候按 {@code id} 升序而不是 {@code create_time}：同一秒内可能连写两条
 * （支付成功 + 卖家交付），时间戳相同，只有自增 id 能定序。
 */
@Mapper
public interface OrderLogMapper {

    @Insert("""
            INSERT INTO ct_order_log (order_id, from_status, to_status, operator_type, operator_id, remark)
            VALUES (#{orderId}, #{fromStatus}, #{toStatus}, #{operatorType}, #{operatorId}, #{remark})
            """)
    int insert(OrderLog log);

    @Select("""
            SELECT id, order_id, from_status, to_status, operator_type, operator_id, remark, create_time
            FROM ct_order_log
            WHERE order_id = #{orderId}
            ORDER BY id
            """)
    List<OrderLog> selectByOrderId(@Param("orderId") Long orderId);
}
