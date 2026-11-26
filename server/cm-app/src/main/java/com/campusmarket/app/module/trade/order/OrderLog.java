package com.campusmarket.app.module.trade.order;

import java.time.LocalDateTime;

/**
 * {@code ct_order_log}：订单状态流转日志（FR-418）。
 *
 * <p>这张表**只追加不修改**。它的价值不在产品界面（详情页 timeline 就是读它），
 * 而在争议处理：买家说「我早付款了」、卖家说「没人告诉我」，唯一能举证的就是这里。
 * 所以 {@code remark} 一律写人话（「买家取消：不想要了」），不写状态码。
 */
public class OrderLog {

    private Long id;
    private Long orderId;
    private Integer fromStatus;
    private Integer toStatus;
    private Integer operatorType;
    private Long operatorId;
    private String remark;
    private LocalDateTime createTime;

    public static OrderLog of(Long orderId, TradeEnums.Status from, TradeEnums.Status to,
                              TradeEnums.OperatorType operatorType, Long operatorId, String remark) {
        OrderLog log = new OrderLog();
        log.setOrderId(orderId);
        log.setFromStatus(from.code());
        log.setToStatus(to.code());
        log.setOperatorType(operatorType.code());
        log.setOperatorId(operatorId);
        log.setRemark(remark == null ? "" : remark);
        return log;
    }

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

    public Integer getFromStatus() {
        return fromStatus;
    }

    public void setFromStatus(Integer fromStatus) {
        this.fromStatus = fromStatus;
    }

    public Integer getToStatus() {
        return toStatus;
    }

    public void setToStatus(Integer toStatus) {
        this.toStatus = toStatus;
    }

    public Integer getOperatorType() {
        return operatorType;
    }

    public void setOperatorType(Integer operatorType) {
        this.operatorType = operatorType;
    }

    public Long getOperatorId() {
        return operatorId;
    }

    public void setOperatorId(Long operatorId) {
        this.operatorId = operatorId;
    }

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }
}
