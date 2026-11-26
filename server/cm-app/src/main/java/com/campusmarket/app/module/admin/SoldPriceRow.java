package com.campusmarket.app.module.admin;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 已售出订单价格行（AI02 价格参考样本）。
 */
public class SoldPriceRow {

    private BigDecimal totalAmount;
    private LocalDateTime createTime;

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(BigDecimal totalAmount) {
        this.totalAmount = totalAmount;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
