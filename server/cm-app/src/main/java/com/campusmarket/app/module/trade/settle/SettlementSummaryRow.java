package com.campusmarket.app.module.trade.settle;

import java.math.BigDecimal;

/**
 * ST02 收入汇总的聚合结果（一条 SQL 出四个数）。
 *
 * <p>拆成 4 条 SQL 也能写，但卖家每打开一次「我的收入」就是 4 次往返；
 * 聚合到一条还剩一个附带好处：四个数**来自同一个快照**，不会出现
 * 「已到账里包含了刚变成已到账的那笔、待入账里还没减掉」的错位。
 */
public class SettlementSummaryRow {

    private BigDecimal arrivedAmount;
    private BigDecimal pendingAmount;
    private Integer waitConfirmCount;
    /** 转人工 + 已过期的单数。不进接口（契约只有 4 个字段），留给日志与后台排查 */
    private Integer abnormalCount;

    public BigDecimal getArrivedAmount() {
        return arrivedAmount;
    }

    public void setArrivedAmount(BigDecimal arrivedAmount) {
        this.arrivedAmount = arrivedAmount;
    }

    public BigDecimal getPendingAmount() {
        return pendingAmount;
    }

    public void setPendingAmount(BigDecimal pendingAmount) {
        this.pendingAmount = pendingAmount;
    }

    public Integer getWaitConfirmCount() {
        return waitConfirmCount;
    }

    public void setWaitConfirmCount(Integer waitConfirmCount) {
        this.waitConfirmCount = waitConfirmCount;
    }

    public Integer getAbnormalCount() {
        return abnormalCount;
    }

    public void setAbnormalCount(Integer abnormalCount) {
        this.abnormalCount = abnormalCount;
    }
}
