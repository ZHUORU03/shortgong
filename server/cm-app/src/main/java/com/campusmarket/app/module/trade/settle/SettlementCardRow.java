package com.campusmarket.app.module.trade.settle;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * ST01 列表行：结算单 + 订单号 + 商品标题（标题取自 {@code ct_order} 的快照，不是现查商品）。
 *
 * <p>{@code cursorId} 只用于游标，不出现在响应里——列表不展示结算单主键，
 * 对外一律用 {@code out_bill_no}（{@code billNo}）。
 */
public class SettlementCardRow {

    private Long cursorId;
    private String outBillNo;
    private BigDecimal totalAmount;
    private BigDecimal platformFee;
    private BigDecimal amount;
    private Integer status;
    private String packageInfo;
    private LocalDateTime requestTime;
    private LocalDateTime createTime;
    private String orderNo;
    private String productTitle;

    public Long getCursorId() {
        return cursorId;
    }

    public void setCursorId(Long cursorId) {
        this.cursorId = cursorId;
    }

    public String getOutBillNo() {
        return outBillNo;
    }

    public void setOutBillNo(String outBillNo) {
        this.outBillNo = outBillNo;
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

    public String getPackageInfo() {
        return packageInfo;
    }

    public void setPackageInfo(String packageInfo) {
        this.packageInfo = packageInfo;
    }

    public LocalDateTime getRequestTime() {
        return requestTime;
    }

    public void setRequestTime(LocalDateTime requestTime) {
        this.requestTime = requestTime;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public String getProductTitle() {
        return productTitle;
    }

    public void setProductTitle(String productTitle) {
        this.productTitle = productTitle;
    }
}
