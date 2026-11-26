package com.campusmarket.app.module.trade.pay;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code ct_payment}：一个订单一行支付记录。
 *
 * <p><b>为什么不按「每次发起支付一行」设计</b>：微信侧的幂等键是 {@code out_trade_no}，
 * 同一订单重复发起支付只会刷新 {@code prepay_id}，商户订单号不变。
 * 若本地每次刷新都插一行，回调时就有多行「待支付」，得靠时间挑最新的一行——
 * 这个挑选逻辑在并发下必然出错。一个订单一行、原地更新，`uk_out_trade_no` 直接就是幂等键。
 *
 * <p>{@code amount} 存**元**（DECIMAL），调微信时 ×100 转分。之所以不在这个表里存分，
 * 是因为对账要跟 {@code ct_order.total_amount} 直接比对，单位不一致最容易出现「差 100 倍」的事故。
 */
public class Payment {

    private Long id;
    private Long orderId;
    private String outTradeNo;
    private String transactionId;
    private String prepayId;
    private BigDecimal amount;
    private Integer status;
    private String payType;
    private String rawNotify;
    private LocalDateTime notifyTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** {@code ct_payment.status}：0待支付 1成功 2失败 3已关闭 */
    public static final int STATUS_UNPAID = 0;
    public static final int STATUS_SUCCESS = 1;
    public static final int STATUS_FAILED = 2;
    public static final int STATUS_CLOSED = 3;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public String getOutTradeNo() {
        return outTradeNo;
    }

    public void setOutTradeNo(String outTradeNo) {
        this.outTradeNo = outTradeNo;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public String getPrepayId() {
        return prepayId;
    }

    public void setPrepayId(String prepayId) {
        this.prepayId = prepayId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public String getPayType() {
        return payType;
    }

    public void setPayType(String payType) {
        this.payType = payType;
    }

    public String getRawNotify() {
        return rawNotify;
    }

    public void setRawNotify(String rawNotify) {
        this.rawNotify = rawNotify;
    }

    public LocalDateTime getNotifyTime() {
        return notifyTime;
    }

    public void setNotifyTime(LocalDateTime notifyTime) {
        this.notifyTime = notifyTime;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }
}
