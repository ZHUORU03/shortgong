package com.campusmarket.app.module.trade.pay;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 支付相关响应体。
 *
 * <p>{@link PayParams} 的五个字段名是**微信 SDK 规定的**，不是本项目可以改的约定：
 * {@code wx.requestPayment} 只认 {@code timeStamp/nonceStr/package/signType/paySign}。
 * 这也是全项目唯一允许出现 Java驼峰与微信字段名不一致的地方（{@code package} 是关键字）。
 */
public final class PayVO {

    private PayVO() {
    }

    /**
     * 小程序 {@code wx.requestPayment} 入参，原样透传，前端**不得**修改任何字段。
     *
     * @param timeStamp 秒级时间戳字符串（微信要求字符串，不是数字）
     * @param packageVal 实际 JSON 字段名是 {@code package}
     */
    public record PayParams(String timeStamp,
                            String nonceStr,
                            @JsonProperty("package") String packageVal,
                            String signType,
                            String paySign) {

        public static PayParams from(WxPayGateway.PaySign sign) {
            return new PayParams(sign.timeStamp(), sign.nonceStr(), sign.packageVal(),
                    sign.signType(), sign.paySign());
        }
    }

    /** O03 响应 */
    public record PrepayResult(PayParams payParams, int payExpireInSec) {
    }

    /** O04 响应 */
    public record PayStatusResult(boolean paid, String tradeStatus, LocalDateTime payTime) {
    }

    /**
     * 内部用：下单事务提交后尝试预支付的结果。
     *
     * <p>{@code payParams} 与 {@code payParamsError} **互斥**，一个非空另一个必为空。
     * 之所以把失败原因作为正常字段返回而不是抛异常：订单已经建好了，
     * 抛异常会让前端以为下单失败而重复下单，结果撞 3004。
     */
    public record PrepayAttempt(PayParams payParams, String payParamsError) {

        public static PrepayAttempt ok(PayParams params) {
            return new PrepayAttempt(params, null);
        }

        public static PrepayAttempt failed(String reason) {
            return new PrepayAttempt(null, reason);
        }
    }

    /** 内部用：预支付所需的订单要素 */
    public record PrepayTarget(BigDecimal amount, String description, LocalDateTime expireAt) {
    }
}
