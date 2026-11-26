package com.campusmarket.app.module.message;

import com.campusmarket.common.exception.BizException;

import java.util.Locale;

/**
 * 消息域码值枚举。
 *
 * <p>消息类型三态与 {@code ct_message.type} 对应：1交易 2系统 3提醒。
 * 前端用大写字符串（TRADE/SYSTEM/ALERT）作过滤与展示，服务端负责互转。
 */
public final class MessageEnums {

    private MessageEnums() {
    }

    /**
     * {@code ct_message.type}：1交易 2系统 3提醒。
     *
     * <p>「交易」是订单/支付/退款/结算的通知（总开关关不掉）；
     * 「提醒」是订阅触发的上新/降价/求购命中（受总开关约束）；「系统」是平台公告。
     */
    public enum Type {
        TRADE(1, "TRADE", "交易"),
        SYSTEM(2, "SYSTEM", "系统"),
        ALERT(3, "ALERT", "提醒");

        private final int code;
        private final String apiName;
        private final String label;

        Type(int code, String apiName, String label) {
            this.code = code;
            this.apiName = apiName;
            this.label = label;
        }

        public int code() {
            return code;
        }

        public String apiName() {
            return apiName;
        }

        public String label() {
            return label;
        }

        public static Type of(Integer code) {
            if (code != null) {
                for (Type t : values()) {
                    if (t.code == code) {
                        return t;
                    }
                }
            }
            // 未知码值归「系统」：不隐藏、不误标为交易
            return SYSTEM;
        }
    }

    /**
     * 解析 type 过滤参数（M01/M04）。空返回 null（查全部）。
     * 非法值抛 1001，而不是静默降级——让前端立刻发现传错了。
     */
    public static Type parseType(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return Type.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw BizException.paramInvalid("type 取值不合法");
        }
    }
}
