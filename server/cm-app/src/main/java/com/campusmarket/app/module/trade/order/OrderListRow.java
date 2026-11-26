package com.campusmarket.app.module.trade.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单列表行（O05）。
 *
 * <p>只取列表要展示的列：列表页最热（小程序「我的订单」每次进入都调），
 * 把 {@code contact_phone_cipher} 这类不该出现在列表里的字段带出来，
 * 早晚上会有人顺手塞进 VO 然后被日志打出来。
 */
public class OrderListRow {

    private String orderNo;
    private Long productId;
    private String productTitle;
    private String productCover;
    private BigDecimal totalAmount;
    private Integer tradeStatus;
    private LocalDateTime createTime;
    private LocalDateTime payExpireTime;
    private LocalDateTime autoConfirmTime;
    private Long buyerId;
    private Long sellerId;
    private String counterpartyNickname;
    private String counterpartyAvatar;

    /**
     * 仅供游标分页使用的订单主键，**不出现在接口响应里**。
     *
     * <p>为什么必须查：游标排序键是 {@code (create_time, id)}，而 {@code id} 不在列表展示字段里。
     * 用 {@code order_no} 代替不可行——它是字符串，字典序与「新旧」无关。
     */
    private Long cursorId;

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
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

    public Integer getTradeStatus() {
        return tradeStatus;
    }

    public void setTradeStatus(Integer tradeStatus) {
        this.tradeStatus = tradeStatus;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public LocalDateTime getPayExpireTime() {
        return payExpireTime;
    }

    public void setPayExpireTime(LocalDateTime payExpireTime) {
        this.payExpireTime = payExpireTime;
    }

    public LocalDateTime getAutoConfirmTime() {
        return autoConfirmTime;
    }

    public void setAutoConfirmTime(LocalDateTime autoConfirmTime) {
        this.autoConfirmTime = autoConfirmTime;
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

    public String getCounterpartyNickname() {
        return counterpartyNickname;
    }

    public void setCounterpartyNickname(String counterpartyNickname) {
        this.counterpartyNickname = counterpartyNickname;
    }

    public String getCounterpartyAvatar() {
        return counterpartyAvatar;
    }

    public void setCounterpartyAvatar(String counterpartyAvatar) {
        this.counterpartyAvatar = counterpartyAvatar;
    }

    public Long getCursorId() {
        return cursorId;
    }

    public void setCursorId(Long cursorId) {
        this.cursorId = cursorId;
    }
}
