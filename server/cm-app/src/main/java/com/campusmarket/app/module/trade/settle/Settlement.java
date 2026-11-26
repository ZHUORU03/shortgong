package com.campusmarket.app.module.trade.settle;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 结算单（{@code ct_settlement}）：一单一结算，钱从这里转给卖家。
 *
 * <p><b>金额全部是下单时的快照</b>（{@code total_amount} / {@code platform_fee} / {@code amount}），
 * 不从 {@code ct_order} 现算：算钱的口径一旦改动（费率调整、最低服务费调整），
 * 已经成交的订单不能被"重算"，否则卖家到手的钱会在确认收货那一刻变少。
 * 库表还有 {@code chk_settle_amount}（{@code amount = total_amount - platform_fee}）兜底。
 *
 * <p>读取时用 {@code map-underscore-to-camel-case} 自动映射，不需要 resultMap。
 */
public class Settlement {

    private Long id;
    private Long orderId;
    private Long sellerId;
    private BigDecimal totalAmount;
    private BigDecimal platformFee;
    private BigDecimal amount;
    /** 0待转账 1转账中 2待收款人确认 3已到账 4失败重试 5转人工 6已过期 */
    private Integer status;
    /** 本次转账模式：AUTH 免确认 / CONFIRM 需收款人确认 */
    private String transferMode;
    /** 本次转账使用的微信授权ID（仅 AUTH 模式有值） */
    private String authorizationId;
    /** 商户转账单号（微信幂等键，唯一）。这是对外暴露的 {@code billNo} */
    private String outBillNo;
    private String transferBillNo;
    /** 微信返回的 package，供 {@code wx.requestMerchantTransfer} 拉起确认页 */
    private String packageInfo;
    private Integer retryCount;
    private LocalDateTime nextRetryTime;
    private String failReason;
    /** 最近一次调用转账的时间；也是「24h 未确认则过期」的起算点 */
    private LocalDateTime requestTime;
    private LocalDateTime arriveTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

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

    public Long getSellerId() {
        return sellerId;
    }

    public void setSellerId(Long sellerId) {
        this.sellerId = sellerId;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(BigDecimal totalAmount) {
        this.totalAmount = totalAmount;
    }

    public BigDecimal getPlatformFee() {
        return platformFee;
    }

    public void setPlatformFee(BigDecimal platformFee) {
        this.platformFee = platformFee;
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

    public String getTransferMode() {
        return transferMode;
    }

    public void setTransferMode(String transferMode) {
        this.transferMode = transferMode;
    }

    public String getAuthorizationId() {
        return authorizationId;
    }

    public void setAuthorizationId(String authorizationId) {
        this.authorizationId = authorizationId;
    }

    public String getOutBillNo() {
        return outBillNo;
    }

    public void setOutBillNo(String outBillNo) {
        this.outBillNo = outBillNo;
    }

    public String getTransferBillNo() {
        return transferBillNo;
    }

    public void setTransferBillNo(String transferBillNo) {
        this.transferBillNo = transferBillNo;
    }

    public String getPackageInfo() {
        return packageInfo;
    }

    public void setPackageInfo(String packageInfo) {
        this.packageInfo = packageInfo;
    }

    public Integer getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(Integer retryCount) {
        this.retryCount = retryCount;
    }

    public LocalDateTime getNextRetryTime() {
        return nextRetryTime;
    }

    public void setNextRetryTime(LocalDateTime nextRetryTime) {
        this.nextRetryTime = nextRetryTime;
    }

    public String getFailReason() {
        return failReason;
    }

    public void setFailReason(String failReason) {
        this.failReason = failReason;
    }

    public LocalDateTime getRequestTime() {
        return requestTime;
    }

    public void setRequestTime(LocalDateTime requestTime) {
        this.requestTime = requestTime;
    }

    public LocalDateTime getArriveTime() {
        return arriveTime;
    }

    public void setArriveTime(LocalDateTime arriveTime) {
        this.arriveTime = arriveTime;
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
