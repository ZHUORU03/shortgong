package com.campusmarket.app.module.system.config;

/**
 * 客户端公共配置（GET /configs/public 的响应体）。
 *
 * <p>字段与 document/api/openapi.yaml 的 {@code PublicConfig} 严格一一对应，不允许多返。
 * 原则：**前端不硬编码任何业务常量**——费率、超时、协议版本全由这里下发，
 * 否则改配置就得发版（小程序发版还要审核，最快 1 天）。
 *
 * @param contactPhone      客服电话
 * @param contactEmail      客服邮箱
 * @param agreementVersion  协议版本；与用户 ct_user.agreement_version 不一致时需重新同意
 * @param agreementUrl      用户协议地址
 * @param privacyUrl        隐私政策地址
 * @param aiEnabled         AI 发布助手总开关（关闭后前端隐藏入口，不是点了报错）
 * @param feeVisibleToBuyer 买家订单页是否展示服务费明细（当前 0=隐藏）
 * @param payTimeoutMinutes 支付超时分钟数，P06 倒计时用
 * @param autoConfirmHours  自动确认收货小时数
 * @param wantedExpireDays  求购有效期天数
 */
public record PublicConfigVO(
        String contactPhone,
        String contactEmail,
        String agreementVersion,
        String agreementUrl,
        String privacyUrl,
        boolean aiEnabled,
        boolean feeVisibleToBuyer,
        int payTimeoutMinutes,
        int autoConfirmHours,
        int wantedExpireDays
) {

    public static PublicConfigVO from(ConfigService config) {
        return new PublicConfigVO(
                config.getString("mk.support.phone", ""),
                config.getString("mk.support.email", ""),
                config.getString("mk.site.agreement.version", "v1.0"),
                config.getString("mk.site.agreement.url", ""),
                config.getString("mk.site.privacy.url", ""),
                config.getBool("mk.ai.enabled", false),
                // mk.fee.buyer.visible 是 INT 0/1，转成布尔再下发
                config.getInt("mk.fee.buyer.visible", 0) == 1,
                config.getInt("mk.order.pay.timeout.minutes", 30),
                config.getInt("mk.order.auto.confirm.hours", 72),
                config.getInt("mk.wanted.expire.days", 15)
        );
    }
}
