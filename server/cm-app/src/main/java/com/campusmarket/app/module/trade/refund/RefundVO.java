package com.campusmarket.app.module.trade.refund;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 退款域响应体。字段名与接口说明书 §4.7 逐字对齐。
 *
 * <p>金额字段全部 {@code BigDecimal}（全局序列化为 {@code "45.00"}）；
 * {@code expireInSec} 等计数用 {@code int}（全局 Long→String 会把计数变字符串）。
 */
public final class RefundVO {

    private RefundVO() {
    }

    // ---------------------------------------------------------------- R01 申请退款

    /**
     * @param expireInSec 卖家处理截止的剩余秒数（48h），前端跳秒
     */
    public record ApplyResult(String refundNo, String status, String statusText,
                              BigDecimal amount, LocalDateTime expireAt, int expireInSec) {
    }

    // ---------------------------------------------------------------- R02 退款详情

    /**
     * 退款详情。{@code evidence} 是 URL 数组（可能为空数组）。
     */
    public record Detail(String refundNo, String orderNo, String status, String statusText,
                         BigDecimal amount, String reasonType, String reason, List<String> evidence,
                         String rejectReason, LocalDateTime createdAt, LocalDateTime expireAt,
                         int expireInSec, LocalDateTime refundAt) {
    }

    // ---------------------------------------------------------------- R03/R04 同意/拒绝

    /**
     * 同意退款 → 退款中；拒绝退款 → 待仲裁。
     */
    public record ActionResult(String status, String statusText) {
    }

    // ---------------------------------------------------------------- R05 撤回

    /**
     * 撤回退款。{@code tradeStatus} 是订单回到的状态（待交付/待确认）。
     */
    public record WithdrawResult(String status, String tradeStatus) {
    }
}
