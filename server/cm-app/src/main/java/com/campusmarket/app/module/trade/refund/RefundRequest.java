package com.campusmarket.app.module.trade.refund;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 退款请求体。
 *
 * <p>{@code reasonType} 用枚举名（{@code NOT_DELIVERED} 等），非法值抛 1001 而不是回落：
 * 退款是争议场景，原因类型错了会误导客服，必须让买家重新选对。
 */
public final class RefundRequest {

    private RefundRequest() {
    }

    /**
     * R01 申请退款。
     *
     * <p>{@code reason} 的 5-300 字校验放 Service（与 {@code reasonType} 关联，
     * 且要回明确文案）；{@code evidence} 0-3 张，URL 形态复用订单域的校验逻辑。
     */
    public record Apply(@NotBlank(message = "请选择退款原因") String reasonType,
                        @NotBlank(message = "请填写退款说明") String reason,
                        List<String> evidence) {
    }

    /**
     * R04 拒绝退款。{@code rejectReason} ≥5 字（Service 校验），≤300。
     */
    public record Reject(@NotBlank(message = "请填写拒绝理由") @Size(max = 300, message = "拒绝理由不能超过 300 字")
                         String rejectReason) {
    }
}
