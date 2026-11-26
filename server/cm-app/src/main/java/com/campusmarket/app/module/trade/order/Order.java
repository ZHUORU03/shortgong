package com.campusmarket.app.module.trade.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code ct_order} 实体。
 *
 * <p><b>{@code activeFlag} 不在这个类里</b>：它是 MySQL 生成列
 * （{@code CASE WHEN trade_status IN (0,1,2,5) THEN 1 ELSE NULL END}），
 * 只由数据库算，Java 侧写它会被 SQL 直接忽略——放进实体只会让人误以为能赋值。
 *
 * <p>金额三件套（{@code totalAmount} / {@code platformFee} / {@code settleAmount}）
 * 是**下单那一刻的快照**，之后改费率也不动这三列：改历史订单金额等于篡改账。
 */
public class Order {

    private Long id;
    private String orderNo;
    private Integer schoolId;
    private Long productId;
    private Long buyerId;
    private Long sellerId;

    /** 商品标题/封面快照：商品被编辑或删除后，订单详情仍要能显示当时买的是什么 */
    private String productTitle;
    private String productCover;

    private BigDecimal totalAmount;
    private BigDecimal platformFee;
    private BigDecimal settleAmount;
    private BigDecimal feeRate;

    private Integer tradeStatus;
    private Integer payStatus;

    private String contactName;
    private byte[] contactPhoneCipher;
    private String contactPhoneTail;

    private Integer deliveryType;
    private String meetPlace;
    private String remark;

    private LocalDateTime payExpireTime;
    private LocalDateTime payTime;
    private LocalDateTime deliverTime;
    private LocalDateTime autoConfirmTime;
    private LocalDateTime finishTime;
    private LocalDateTime cancelTime;
    private String cancelReason;
    private Integer confirmType;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public Integer getSchoolId() {
        return schoolId;
    }

    public void setSchoolId(Integer schoolId) {
        this.schoolId = schoolId;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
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

    public String getProductTitle() {
        return productTitle;
    }

    public void setProductTitle(String productTitle) {
        this.productTitle = productTitle;
    }

    public String getProductCover() {
        return productCover;
    }

    public void setProductCover(String productCover) {
        this.productCover = productCover;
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

    public BigDecimal getSettleAmount() {
        return settleAmount;
    }

    public void setSettleAmount(BigDecimal settleAmount) {
        this.settleAmount = settleAmount;
    }

    public BigDecimal getFeeRate() {
        return feeRate;
    }

    public void setFeeRate(BigDecimal feeRate) {
        this.feeRate = feeRate;
    }

    public Integer getTradeStatus() {
        return tradeStatus;
    }

    public void setTradeStatus(Integer tradeStatus) {
        this.tradeStatus = tradeStatus;
    }

    public Integer getPayStatus() {
        return payStatus;
    }

    public void setPayStatus(Integer payStatus) {
        this.payStatus = payStatus;
    }

    public String getContactName() {
        return contactName;
    }

    public void setContactName(String contactName) {
        this.contactName = contactName;
    }

    public byte[] getContactPhoneCipher() {
        return contactPhoneCipher;
    }

    public void setContactPhoneCipher(byte[] contactPhoneCipher) {
        this.contactPhoneCipher = contactPhoneCipher;
    }

    public String getContactPhoneTail() {
        return contactPhoneTail;
    }

    public void setContactPhoneTail(String contactPhoneTail) {
        this.contactPhoneTail = contactPhoneTail;
    }

    public Integer getDeliveryType() {
        return deliveryType;
    }

    public void setDeliveryType(Integer deliveryType) {
        this.deliveryType = deliveryType;
    }

    public String getMeetPlace() {
        return meetPlace;
    }

    public void setMeetPlace(String meetPlace) {
        this.meetPlace = meetPlace;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public LocalDateTime getPayExpireTime() {
        return payExpireTime;
    }

    public void setPayExpireTime(LocalDateTime payExpireTime) {
        this.payExpireTime = payExpireTime;
    }

    public LocalDateTime getPayTime() {
        return payTime;
    }

    public void setPayTime(LocalDateTime payTime) {
        this.payTime = payTime;
    }

    public LocalDateTime getDeliverTime() {
        return deliverTime;
    }

    public void setDeliverTime(LocalDateTime deliverTime) {
        this.deliverTime = deliverTime;
    }

    public LocalDateTime getAutoConfirmTime() {
        return autoConfirmTime;
    }

    public void setAutoConfirmTime(LocalDateTime autoConfirmTime) {
        this.autoConfirmTime = autoConfirmTime;
    }

    public LocalDateTime getFinishTime() {
        return finishTime;
    }

    public void setFinishTime(LocalDateTime finishTime) {
        this.finishTime = finishTime;
    }

    public LocalDateTime getCancelTime() {
        return cancelTime;
    }

    public void setCancelTime(LocalDateTime cancelTime) {
        this.cancelTime = cancelTime;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public Integer getConfirmType() {
        return confirmType;
    }

    public void setConfirmType(Integer confirmType) {
        this.confirmType = confirmType;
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
