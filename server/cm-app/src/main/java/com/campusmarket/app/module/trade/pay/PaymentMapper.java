package com.campusmarket.app.module.trade.pay;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付记录读写。
 *
 * <p><b>三个写操作都是 CAS 或「只覆盖回调原文」</b>，没有一处无条件 UPDATE：
 * 支付回调可能重推十几次，每次都要能安全落地。
 */
@Mapper
public interface PaymentMapper {

    @Insert("""
            INSERT INTO ct_payment (order_id, out_trade_no, amount, status, pay_type)
            VALUES (#{orderId}, #{outTradeNo}, #{amount}, 0, 'JSAPI')
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Payment payment);

    @Select("""
            SELECT id, order_id, out_trade_no, transaction_id, prepay_id, amount, status, pay_type,
                   notify_time, create_time, update_time
            FROM ct_payment
            WHERE out_trade_no = #{outTradeNo}
            """)
    Payment selectByOutTradeNo(@Param("outTradeNo") String outTradeNo);

    /** 刷新 {@code prepay_id}：同一订单重复发起支付只更新这一列，不新建行 */
    @Update("""
            UPDATE ct_payment
            SET prepay_id = #{prepayId}
            WHERE out_trade_no = #{outTradeNo}
            """)
    int updatePrepayId(@Param("outTradeNo") String outTradeNo, @Param("prepayId") String prepayId);

    /**
     * 回调先落地原文。
     *
     * <p>单独一条 SQL 而不是跟 {@link #casPaySuccess} 合并：验签通过但金额不符、
     * 或订单已被取消时，业务上不允许改状态，但**报文必须留下**——
     * 否则第二天对账发现「微信说收到钱了、本地没记录」，没有任何原始凭证可复盘。
     */
    @Update("""
            UPDATE ct_payment
            SET raw_notify = #{rawNotify}, notify_time = #{notifyTime}
            WHERE out_trade_no = #{outTradeNo}
            """)
    int saveRawNotify(@Param("outTradeNo") String outTradeNo,
                      @Param("rawNotify") String rawNotify,
                      @Param("notifyTime") LocalDateTime notifyTime);

    /**
     * 支付成功 0→1。影响 0 行即「已处理过」，调用方直接返回成功给微信。
     *
     * <p>{@code transaction_id} 有唯一索引（{@code uk_transaction_id}），
     * 同一笔微信订单号不可能落到两个商户单号上——真出现了会 1062，
     * 那是安全事件（有人在重放别人的支付），必须让异常冒出去触发告警，不能吞。
     */
    @Update("""
            UPDATE ct_payment
            SET status = 1, transaction_id = #{transactionId}
            WHERE out_trade_no = #{outTradeNo} AND status = 0
            """)
    int casPaySuccess(@Param("outTradeNo") String outTradeNo,
                      @Param("transactionId") String transactionId);

    /** 关单：0→3。已支付的不动（{@code status = 0} 条件），避免把成功支付关掉 */
    @Update("""
            UPDATE ct_payment SET status = 3 WHERE out_trade_no = #{outTradeNo} AND status = 0
            """)
    int casClose(@Param("outTradeNo") String outTradeNo);

    /** 供对账与「记录金额」核对：只读金额，避免把整行（含 raw_notify）拉出来 */
    @Select("SELECT amount FROM ct_payment WHERE out_trade_no = #{outTradeNo}")
    BigDecimal selectAmount(@Param("outTradeNo") String outTradeNo);
}
