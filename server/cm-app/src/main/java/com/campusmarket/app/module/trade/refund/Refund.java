package com.campusmarket.app.module.trade.refund;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code ct_refund} 实体：退款单（仅全额退款）。
 *
 * <p><b>{@code activeFlag} 不在此类</b>：它是 MySQL 生成列
 * （{@code CASE WHEN status IN (0,1,2) THEN 1 ELSE NULL END}），只由数据库算。
 *
 * <p><b>金额是订单成交价的快照</b>（{@code amount = ct_order.total_amount}），
 * 与 PRD「全额退款、不支持部分退款」对齐。退款到账后订单置 {@code REFUNDED}，
 * {@code pay_status=2}，商品若仍在「交易中」则放回在售。
 */
public class Refund {

    private Long id;
    private String refundNo;
    private Long orderId;
    private Long buyerId;
    private Long sellerId;
    private BigDecimal amount;
    private Integer reasonType;
    private String reason;
    private String evidence;
    private Integer status;
    private String rejectReason;
    private Long arbitrateBy;
    private String arbitrateRemark;
    private LocalDateTime arbitrateTime;
    private String wxRefundId;
    private LocalDateTime refundTime;
    private LocalDateTime expireTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getRefundNo() {
        return refundNo;
    }

    public void setRefundNo(String refundNo) {
        this.refundNo = refundNo;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    public Long getBuyerId() {
        return buyerId;
    }

    public void setBuyerId(Long buyerId) {
        this.buyerId = buyerId;
    }

    public Long getSellerId() {
        return sellerId;
    }

    public void setSellerId(Long sellerId) {
        this.sellerId = sellerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public Integer getReasonType() {
        return reasonType;
    }

    public void setReasonType(Integer reasonType) {
        this.reasonType = reasonType;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public String getEvidence() {
        return evidence;
    }

    public void setEvidence(String evidence) {
        this.evidence = evidence;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public String getRejectReason() {
        return rejectReason;
    }

    public void setRejectReason(String rejectReason) {
        this.rejectReason = rejectReason;
    }

    public Long getArbitrateBy() {
        return arbitrateBy;
    }

    public void setArbitrateBy(Long arbitrateBy) {
        this.arbitrateBy = arbitrateBy;
    }

    public String getArbitrateRemark() {
        return arbitrateRemark;
    }

    public void setArbitrateRemark(String arbitrateRemark) {
        this.arbitrateRemark = arbitrateRemark;
    }

    public LocalDateTime getArbitrateTime() {
        return arbitrateTime;
    }

    public void setArbitrateTime(LocalDateTime arbitrateTime) {
        this.arbitrateTime = arbitrateTime;
    }

    public String getWxRefundId() {
        return wxRefundId;
    }

    public void setWxRefundId(String wxRefundId) {
        this.wxRefundId = wxRefundId;
    }

    public LocalDateTime getRefundTime() {
        return refundTime;
    }

    public void setRefundTime(LocalDateTime refundTime) {
        this.refundTime = refundTime;
    }

    public LocalDateTime getExpireTime() {
        return expireTime;
    }

    public void setExpireTime(LocalDateTime expireTime) {
        this.expireTime = expireTime;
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
