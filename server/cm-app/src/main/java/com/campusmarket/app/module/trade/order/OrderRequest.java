package com.campusmarket.app.module.trade.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 订单请求体。
 *
 * <p>{@code productId} 用 {@code String} 而不是 {@code Long}：全局约定 ID 在 JSON 里是字符串
 * （BIGINT 超过 2^53 后 JS 会丢精度）。这里收字符串再由 Service 解析，
 * 好处是「前端按契约传」和「后端按契约收」保持一致；若声明成 Long，
 * Jackson 遇到 {@code "1024"} 也能转，但遇到 20 位 ID 已经在传输途中丢过精度了。
 */
public final class OrderRequest {

    private OrderRequest() {
    }

    /**
     * O02 创建订单。
     *
     * <p>{@code meetPlace} 不加 {@code @NotBlank}：交付方式是「校内自提」时这个字段本就该为空，
     * 「面交必填」是跨字段规则，留在 Service 里判断，这样错误码还能是 {@code 1001} + 明确文案。
     *
     * <p>{@code expectedPrice} 不是「让前端算钱」，而是**价格变更检测**：
     * 用户看到 45 元、点下单，卖家这时改成 50 元，服务端必须拒绝并要求确认，
     * 否则买家会在不知情的情况下多付 5 元——这类客诉一旦发生无法举证。
     */
    public record Create(@NotBlank(message = "请指定商品") String productId,
                         @NotBlank(message = "请填写联系人")
                         @Size(min = 2, max = 20, message = "联系人需 2-20 个字") String contactName,
                         @NotBlank(message = "请填写手机号")
                         @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确") String phone,
                         @NotBlank(message = "请选择交付方式") String deliveryType,
                         @Size(max = 50, message = "约见地点不能超过 50 字") String meetPlace,
                         @Size(max = 100, message = "备注不能超过 100 字") String remark,
                         @NotBlank(message = "缺少价格校验参数") String expectedPrice) {
    }

    /** O08 取消订单。{@code reason} 是枚举名，非法值不报错（见 {@code CancelReason.parse}） */
    public record Cancel(String reason) {
    }

    /**
     * O09 上传交付凭证。
     *
     * <p>{@code images} 不加 {@code @Size(min=1)}：空数组要回 {@code 3007}
     * （「请上传 1-3 张交付凭证」），而 Bean Validation 的默认文案是「个数必须在1和3之间」，
     * 对用户来说不像人话。数量与 URL 形态一起在 Service 里校验。
     *
     * <p>{@code note} 落在 {@code ct_order_log.remark}，不进 {@code ct_order_proof}——
     * 凭证表只存图，文案是「这次交付的说明」，属于时间线而不是图片属性。
     */
    public record Proof(List<String> images,
                        @Size(max = 200, message = "说明不能超过 200 字") String note) {
    }

    /**
     * O10 确认收货。
     *
     * <p>{@code confirmed} 是前端二次弹窗的勾选结果，缺失或 false 一律 1001：
     * 确认收货是「不可撤销」的动作（确认后钱就开始转给卖家），
     * 一次误触的代价是一个退款工单，所以要求显式传 true。
     */
    public record Confirm(Boolean confirmed) {
    }
}
