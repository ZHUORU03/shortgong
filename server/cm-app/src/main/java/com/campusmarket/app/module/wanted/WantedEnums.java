package com.campusmarket.app.module.wanted;

import com.campusmarket.common.exception.BizException;

import java.util.List;
import java.util.Locale;

/**
 * 求购域码值枚举。
 *
 * <p>求购是「第二类供给」：没有订单、没有资金流转，生命周期比订单简单得多——
 * 发布 → 有效 15 天 → 解决/关闭/过期。所以状态机也比订单轻：只有「有效」态有动作，
 * 终态（已解决/已过期/已关闭/违规下架）一律只读。
 */
public final class WantedEnums {

    private WantedEnums() {
    }

    /**
     * {@code ct_wanted.status}：0有效 1已解决 2已过期 3已关闭 4违规下架。
     *
     * <p>「已过期」不是用户主动操作，而是 15 天到期的结果；「已关闭」是发布人主动关；
     * 「违规下架」是后台处置。三者语义不同，不能合并。
     */
    public enum Status {
        ACTIVE(0, "ACTIVE", "有效"),
        RESOLVED(1, "RESOLVED", "已解决"),
        EXPIRED(2, "EXPIRED", "已过期"),
        CLOSED(3, "CLOSED", "已关闭"),
        VIOLATED(4, "VIOLATED", "已下架");

        private final int code;
        private final String apiName;
        private final String label;

        Status(int code, String apiName, String label) {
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

        public static Status of(Integer code) {
            if (code != null) {
                for (Status s : values()) {
                    if (s.code == code) {
                        return s;
                    }
                }
            }
            // 未知码值按「已过期」处理：宁可不让用户再操作，也不能把坏数据当「有效」放回广场
            return EXPIRED;
        }

        public boolean isTerminal() {
            return this != ACTIVE;
        }
    }

    /**
     * 求购按钮动作。与订单的 {@code Action} 同理：前端只渲染不判断。
     *
     * <p>「我有」入口（去发布商品）不在动作里：那是跳转行为，不是状态变更，
     * 前端拿详情里的字段就能拼跳转，不需要服务端授权。
     */
    public enum Action {
        CONTACT("联系 TA"),
        RESOLVE("标记已解决"),
        CLOSE("关闭"),
        REPUBLISH("重新发布");

        private final String text;

        Action(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    /**
     * 某状态下可执行的动作（我的求购 W08 用；广场/详情只展示 ACTIVE 态）。
     *
     * <p>规则只有一条：<b>只有「有效」态有动作</b>，且区分「是否本人」——
     * 广场上别人的求购能「联系 TA」，自己的求购能「解决/关闭」，已解决的能「重新发布」。
     */
    public static List<Action> actionsOf(Status status, boolean mine) {
        if (status == Status.ACTIVE) {
            return mine ? List.of(Action.RESOLVE, Action.CLOSE) : List.of(Action.CONTACT);
        }
        if (mine) {
            return status == Status.RESOLVED ? List.of(Action.REPUBLISH) : List.of();
        }
        return List.of();
    }

    /**
     * 求购联系方式类型（发布时的 {@code contact} 对象，至少一项）。
     *
     * <p>手机号加密存 {@code contact_phone_cipher}，微信/QQ 明文存（非敏感联系方式）。
     */
    public record ContactInput(String phone, String wechat, String qq) {

        public boolean isEmpty() {
            return (phone == null || phone.isBlank())
                    && (wechat == null || wechat.isBlank())
                    && (qq == null || qq.isBlank());
        }

        public static ContactInput parse(String phone, String wechat, String qq) {
            return new ContactInput(phone, wechat, qq);
        }
    }

    /** 解析状态过滤参数（W01 的 status；非法值抛 1001） */
    public static Status parseStatus(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return Status.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw BizException.paramInvalid("status 取值不合法");
        }
    }
}
