package com.campusmarket.app.module.subscription;

import com.campusmarket.common.exception.BizException;

import java.util.Locale;

/**
 * 订阅域码值枚举。
 *
 * <p>{@code ct_subscription.type}：1关键词 2分类 3收藏降价 4求购命中。
 * 对外 API 只暴露关键词与分类两种；收藏降价由收藏行为隐式创建/删除（P06），
 * 求购命中由后续推送任务写入，均不经过订阅 API。
 */
public final class SubscriptionEnums {

    private SubscriptionEnums() {
    }

    public enum Type {
        KEYWORD(1, "KEYWORD"),
        CATEGORY(2, "CATEGORY"),
        PRICE_DROP(3, "PRICE_DROP"),
        WANTED_HIT(4, "WANTED_HIT");

        private final int code;
        private final String apiName;

        Type(int code, String apiName) {
            this.code = code;
            this.apiName = apiName;
        }

        public int code() {
            return code;
        }

        public String apiName() {
            return apiName;
        }

        public static Type of(Integer code) {
            if (code != null) {
                for (Type t : values()) {
                    if (t.code == code) {
                        return t;
                    }
                }
            }
            return null;
        }
    }

    /** 解析订阅类型入参（M06）。只接受 KEYWORD/CATEGORY，非法抛 1001。 */
    public static Type parseType(String name) {
        if (name == null || name.isBlank()) {
            throw BizException.paramInvalid("type 不能为空");
        }
        try {
            Type t = Type.valueOf(name.trim().toUpperCase(Locale.ROOT));
            if (t != Type.KEYWORD && t != Type.CATEGORY) {
                throw BizException.paramInvalid("type 只支持 KEYWORD/CATEGORY");
            }
            return t;
        } catch (IllegalArgumentException e) {
            throw BizException.paramInvalid("type 取值不合法");
        }
    }

    /** 微信一次性订阅消息模板键（M09 合法取值，与契约 §4.10 一致） */
    public static final java.util.Set<String> TEMPLATE_KEYS = java.util.Set.of(
            "PAY_SUCCESS", "TO_CONFIRM", "REFUND_RESULT", "SETTLE_ARRIVE",
            "NEW_PRODUCT", "PRICE_DROP", "WANTED_HIT");

    /** 归一化模板键（M09）。trim + 大写；非法抛 1001。 */
    public static String normalizeTemplateKey(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.paramInvalid("templateKey 不能为空");
        }
        String key = raw.trim().toUpperCase(Locale.ROOT);
        if (!TEMPLATE_KEYS.contains(key)) {
            throw BizException.paramInvalid("templateKey 取值不合法");
        }
        return key;
    }
}
