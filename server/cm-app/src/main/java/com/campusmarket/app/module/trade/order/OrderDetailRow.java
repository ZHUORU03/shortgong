package com.campusmarket.app.module.trade.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单详情行（O06）：订单 + 成色 + 买卖双方资料，一次 join 取完。
 *
 * <p><b>{@code contactPhoneCipher} 在这里是必须的</b>：详情接口要按角色决定是否解密展示，
 * 解密动作留在 Service。但它是 {@code byte[]}，绝不能直接进任何 VO / 日志——
 * 上一次有人把密文当 Base64 打进 debug 日志，等于把联系方式用可逆方式泄露了。
 */
public class OrderDetailRow {

    private Long id;
    private String orderNo;
    private Integer schoolId;
    private Long productId;
    private Long buyerId;
    private Long sellerId;
    private String productTitle;
    private String productCover;
    private BigDecimal totalAmount;
    private BigDecimal platformFee;
    private BigDecimal settleAmount;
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

    private Integer condLevel;
    /**
     * 卖家在商品上留的联系方式（买家视角要看的那个）。
     *
     * <p>和 {@code contactPhoneCipher}（买家下单时填的）是**两个人**的号码，
     * 档 4 只查了后者，导致买家在详情页看到的是自己的手机号——
     * 一个「看起来完全正常」的字段，只有真的用买家账号点进订单才会发现。
     */
    private byte[] productContactCipher;
    private String productContactTail;
    private String buyerNickname;
    private String buyerAvatar;
    private String sellerNickname;
    private String sellerAvatar;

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

    public Integer getCondLevel() {
        return condLevel;
    }

    public void setCondLevel(Integer condLevel) {
        this.condLevel = condLevel;
    }

    public String getBuyerNickname() {
        return buyerNickname;
    }

    public void setBuyerNickname(String buyerNickname) {
        this.buyerNickname = buyerNickname;
    }

    public String getBuyerAvatar() {
        return buyerAvatar;
    }

    public void setBuyerAvatar(String buyerAvatar) {
        this.buyerAvatar = buyerAvatar;
    }

    public String getSellerNickname() {
        return sellerNickname;
    }

    public void setSellerNickname(String sellerNickname) {
        this.sellerNickname = sellerNickname;
    }

    public String getSellerAvatar() {
        return sellerAvatar;
    }

    public void setSellerAvatar(String sellerAvatar) {
        this.sellerAvatar = sellerAvatar;
    }

    public byte[] getProductContactCipher() {
        return productContactCipher;
    }

    public void setProductContactCipher(byte[] productContactCipher) {
        this.productContactCipher = productContactCipher;
    }

    public String getProductContactTail() {
        return productContactTail;
    }

    public void setProductContactTail(String productContactTail) {
        this.productContactTail = productContactTail;
    }
}
