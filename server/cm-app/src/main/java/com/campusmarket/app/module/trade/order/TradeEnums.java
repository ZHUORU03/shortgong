package com.campusmarket.app.module.trade.order;

import com.campusmarket.common.exception.BizException;

import java.util.List;
import java.util.Locale;

/**
 * 订单域的全部码值枚举，集中一处。
 *
 * <p><b>为什么把状态机放在枚举里而不是 Service</b>：{@code actions} 是详情/列表接口里
 * <b>唯一</b>的按钮来源（接口说明书 §4.5 API-O06：「前端不自己判断，避免卖家能看到确认收货按钮这类越权 UI」）。
 * 既然前端完全依赖它，那么「某状态某角色能做哪些动作」就是接口契约的一部分，
 * 必须和状态码本身待在一起，否则改状态机要同时找三个地方。
 *
 * <p>数据库存数字、接口出字符串（§1.6）：数字只在这一层出现。
 */
public final class TradeEnums {

    private TradeEnums() {
    }

    /**
     * {@code ct_order.trade_status}：0待支付 1待交付 2待确认 3已完成 4已取消 5退款中 6已退款。
     *
     * <p>注意 5/6 与 {@code pay_status} 的组合：退款中/已退款时 {@code pay_status} 分别是 1/2，
     * 两者不是同一个维度——{@code trade_status} 描述「交易走到哪」，
     * {@code pay_status} 描述「钱在哪」。混用会让「已退款但订单还显示已支付」这类 bug 无法表达。
     */
    public enum Status {
        WAIT_PAY(0, "待支付"),
        WAIT_DELIVER(1, "待交付"),
        WAIT_CONFIRM(2, "待确认收货"),
        FINISHED(3, "已完成"),
        CANCELED(4, "已取消"),
        REFUNDING(5, "退款中"),
        REFUNDED(6, "已退款");

        private final int code;
        private final String label;

        Status(int code, String label) {
            this.code = code;
            this.label = label;
        }

        public int code() {
            return code;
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
            // 未知码值不当作「已完成」也不当作「待支付」，而是取消：
            // 让用户看到一个「不可再操作」的终态，而不是把一个坏数据变成一个可付款的订单
            return CANCELED;
        }

        /** 是否已终结（不再有可执行动作） */
        public boolean isTerminal() {
            return this == FINISHED || this == CANCELED || this == REFUNDED;
        }
    }

    /** {@code ct_order.pay_status}：0未支付 1已支付 2已退款 */
    public enum PayStatus {
        UNPAID(0), PAID(1), REFUNDED(2);

        private final int code;

        PayStatus(int code) {
            this.code = code;
        }

        public int code() {
            return code;
        }
    }

    /**
     * {@code ct_settlement.status}：0待转账 1转账中 2待收款人确认 3已到账 4失败重试 5转人工 6已过期。
     *
     * <p><b>为什么结算状态不并进 {@link Status}</b>：订单描述「交易走到哪」，结算描述「钱到没到卖家」，
     * 两者生命周期不同——订单在确认收货那一刻就终态了，而结算还要在微信侧等卖家确认收款，
     * 甚至可能重试一天。合并会让「订单已完成但钱没到」这种真实状态无处表达。
     *
     * <p>{@code apiName} 与 openapi {@code SettleStatus} 枚举逐字对齐（含拼写 {@code TRANSFERING}）：
     * 契约已对外发布，值不能为了英文语法好看而改，前端按它做 tab。
     */
    public enum SettleStatus {
        WAIT_TRANSFER(0, "WAIT_TRANSFER", "待转账"),
        TRANSFERING(1, "TRANSFERING", "转账中"),
        WAIT_CONFIRM(2, "WAIT_CONFIRM", "待确认收款"),
        ARRIVED(3, "ARRIVED", "已到账"),
        RETRYING(4, "RETRYING", "重试中"),
        MANUAL(5, "MANUAL", "转人工处理"),
        EXPIRED(6, "EXPIRED", "已过期");

        private final int code;
        private final String apiName;
        private final String label;

        SettleStatus(int code, String apiName, String label) {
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

        public static SettleStatus of(Integer code) {
            if (code != null) {
                for (SettleStatus s : values()) {
                    if (s.code == code) {
                        return s;
                    }
                }
            }
            // 未知码值按「转人工」处理：结算单显示「处理中」比显示「已到账」安全得多
            return MANUAL;
        }

        /** 是否已终结（不再自动重试）。{@code MANUAL}/{@code EXPIRED} 都算终结：需要人介入 */
        public boolean isTerminal() {
            return this == ARRIVED || this == MANUAL || this == EXPIRED;
        }

        /** 钱还在路上（用于「收入汇总」的待入账口径） */
        public boolean isPending() {
            return this == WAIT_TRANSFER || this == TRANSFERING || this == WAIT_CONFIRM || this == RETRYING;
        }
    }

    /**
     * {@code ct_refund.status}：0待卖家处理 1待仲裁 2退款中 3已退款 4已驳回 5已撤回。
     *
     * <p>与 {@link Status} 分离的原因同 {@link SettleStatus}：订单的「退款中」是
     * {@code trade_status=5} 这一个码，但退款单自身有「等卖家点同意 / 等客服仲裁 / 等微信到账」
     * 三个子阶段，塞进订单状态会让「买家到底在等谁」无法表达。
     *
     * <p>{@code apiName} 与 openapi {@code RefundStatus} 枚举逐字对齐，前端按它渲染退款进度条。
     */
    public enum RefundStatus {
        WAIT_SELLER(0, "WAIT_SELLER", "待卖家处理"),
        WAIT_ARBITRATE(1, "WAIT_ARBITRATE", "待客服仲裁"),
        REFUNDING(2, "REFUNDING", "退款中"),
        REFUNDED(3, "REFUNDED", "已退款"),
        REJECTED(4, "REJECTED", "已驳回"),
        WITHDRAWN(5, "WITHDRAWN", "已撤回");

        private final int code;
        private final String apiName;
        private final String label;

        RefundStatus(int code, String apiName, String label) {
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

        public static RefundStatus of(Integer code) {
            if (code != null) {
                for (RefundStatus s : values()) {
                    if (s.code == code) {
                        return s;
                    }
                }
            }
            // 未知码值按「待仲裁」处理：宁可显示「等人工」也不显示「已退款」，
            // 后者会让买家以为钱已经退了但实际没有
            return WAIT_ARBITRATE;
        }

        /** 处理中（{@code ct_refund.active_flag=1}）：仍占着「一单一笔处理中退款」的坑 */
        public boolean isActive() {
            return this == WAIT_SELLER || this == WAIT_ARBITRATE || this == REFUNDING;
        }

        /** 终态 */
        public boolean isTerminal() {
            return this == REFUNDED || this == REJECTED || this == WITHDRAWN;
        }
    }

    /** {@code ct_order.confirm_type}：0未确认 1买家手动 2系统自动 */
    public enum ConfirmType {
        NONE(0, "NONE"),
        MANUAL(1, "MANUAL"),
        AUTO(2, "AUTO");

        private final int code;
        private final String apiName;

        ConfirmType(int code, String apiName) {
            this.code = code;
            this.apiName = apiName;
        }

        public int code() {
            return code;
        }

        /** 接口里出现的字符串值（O10 的 {@code confirmType}） */
        public String apiName() {
            return apiName;
        }

        public static ConfirmType of(Integer code) {
            if (code != null) {
                for (ConfirmType t : values()) {
                    if (t.code == code) {
                        return t;
                    }
                }
            }
            return NONE;
        }
    }

    /** 视角。由服务端按 {@code uid} 与订单的买卖方比对推导，**不接受前端传入** */
    public enum Role {
        BUY, SELL;

        public static Role parse(String name) {
            if (name == null || name.isBlank()) {
                throw BizException.paramInvalid("请指定查询视角");
            }
            try {
                return valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw BizException.paramInvalid("role 只能是 BUY 或 SELL");
            }
        }
    }

    /**
     * 订单按钮动作。前端只渲染，不判断。
     *
     * <p>值域是全量状态机的，包含档 5/6 才实现的 {@code UPLOAD_PROOF} / {@code APPLY_REFUND} 等：
     * 契约里 {@code actions} 描述的是「这个人此刻在业务上能做什么」，不是「后端此刻实现了什么」。
     * 若按实现裁剪，小程序上线一部分功能后必须回头改这个枚举，反而更容易漏。
     */
    public enum Action {
        PAY("去支付"),
        CANCEL("取消订单"),
        /**
         * 查看对方联系方式（O07）。
         *
         * <p>它和 {@link #CONFIRM} 这类动作的区别是「不改变任何状态」——之所以仍要进这个枚举，
         * 是因为前端只渲染 {@code actions} 里的按钮：没有它，小程序要么写死一个「联系对方」按钮
         * （于是未支付也能点，点进去吃 3008），要么只能整块隐藏。
         *
         * <p>只出现在 <b>已支付</b> 的状态里（待交付 / 待确认 / 退款中）：未支付时连按钮都不给，
         * 这比给了按钮再报错少一次客诉。
         */
        VIEW_CONTACT("查看联系方式"),
        UPLOAD_PROOF("上传交付凭证"),
        CONFIRM("确认收货"),
        APPLY_REFUND("申请退款"),
        VIEW_REFUND("查看退款"),
        HANDLE_REFUND("处理退款");

        private final String text;

        Action(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    /**
     * 某状态 + 某角色下可执行的动作，有序（前端按顺序渲染，第一个是主按钮）。
     *
     * <p>这张表就是状态机的定义，改这里等于改业务。四条硬规则：
     * <ol>
     *   <li><b>买家</b>才能付款、取消（未支付）、确认收货、申请退款；</li>
     *   <li><b>卖家</b>才能上传交付凭证、处理退款；<b>永远不能确认收货</b>（唯一完成入口是买家，避免自买自卖刷单）；</li>
     *   <li>已取消/已退款/已完成不再有动作；</li>
     *   <li>{@code VIEW_CONTACT} 只在<b>已支付且未终结</b>的状态出现——未支付时连按钮都不给。</li>
     * </ol>
     */
    public static List<Action> actionsOf(Status status, Role role) {
        boolean buyer = role == Role.BUY;
        return switch (status) {
            case WAIT_PAY -> buyer ? List.of(Action.PAY, Action.CANCEL) : List.of();
            case WAIT_DELIVER -> buyer
                    ? List.of(Action.VIEW_CONTACT)
                    : List.of(Action.UPLOAD_PROOF, Action.VIEW_CONTACT);
            case WAIT_CONFIRM -> buyer
                    ? List.of(Action.CONFIRM, Action.APPLY_REFUND, Action.VIEW_CONTACT)
                    : List.of(Action.VIEW_CONTACT);
            case REFUNDING -> buyer
                    ? List.of(Action.VIEW_REFUND, Action.VIEW_CONTACT)
                    : List.of(Action.HANDLE_REFUND, Action.VIEW_CONTACT);
            case FINISHED, CANCELED, REFUNDED -> List.of();
        };
    }

    /**
     * 列表/详情的主按钮（O05 的 {@code primaryAction}）。
     *
     * <p>与 {@link #actionsOf} 的区别：这里是**给用户看的一句话**，没有动作时也要给文案
     * （「等待卖家发货」比留空更让人安心），所以返回对象而不仅是枚举。
     *
     * @return {@code null} 表示确实没有主按钮（已终结的订单只显示状态文案，不显示按钮）
     */
    public static Primary primaryActionOf(Status status, Role role) {
        boolean buyer = role == Role.BUY;
        return switch (status) {
            case WAIT_PAY -> buyer
                    ? new Primary(Action.PAY, "去支付")
                    : new Primary(null, "等待买家付款");
            case WAIT_DELIVER -> buyer
                    ? new Primary(null, "等待卖家交付")
                    : new Primary(Action.UPLOAD_PROOF, "上传交付凭证");
            case WAIT_CONFIRM -> buyer
                    ? new Primary(Action.CONFIRM, "确认收货")
                    : new Primary(null, "等待买家确认收货");
            case REFUNDING -> buyer
                    ? new Primary(Action.VIEW_REFUND, "退款处理中")
                    : new Primary(Action.HANDLE_REFUND, "处理退款");
            case FINISHED -> new Primary(null, "交易完成");
            case CANCELED -> new Primary(null, "订单已取消");
            case REFUNDED -> new Primary(null, "已退款");
        };
    }

    /**
     * @param action 为 {@code null} 时前端只渲染文案、不渲染可点按钮
     */
    public record Primary(Action action, String text) {

        /** 接口里的 {@code action} 字段：无动作时是 null 而不是空串（§1.6「空必须是 null」） */
        public String actionName() {
            return action == null ? null : action.name();
        }
    }

    /**
     * 倒计时字段名。前端拿到 {@code remainSec} 自己跳秒，**不用本地时钟减时间**
     * （手机时间可改，§1.6）。
     */
    public enum CountdownField {
        PAY_EXPIRE("payExpire"),
        AUTO_CONFIRM("autoConfirm");

        private final String fieldName;

        CountdownField(String fieldName) {
            this.fieldName = fieldName;
        }

        public String fieldName() {
            return fieldName;
        }
    }

    /** {@code ct_order.cancel_reason} 的前端可选原因（写成文本落库，便于直接阅读） */
    public enum CancelReason {
        NOT_WANT("不想要了"),
        WRONG_INFO("信息填错了"),
        OTHER("其他原因");

        private final String text;

        CancelReason(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }

        /**
         * 解析；非法值不报错而是回落 {@code OTHER}。
         *
         * <p>取消订单是「用户想离开」的动作，因为一个可选原因写错就拦住他，
         * 只会让这笔未支付订单一直占着商品。原因的价值远低于放行。
         */
        public static CancelReason parse(String name) {
            if (name == null || name.isBlank()) {
                return NOT_WANT;
            }
            try {
                return valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return OTHER;
            }
        }
    }

    /** {@code ct_order_log.operator_type}：1买家 2卖家 3系统 4管理员 */
    public enum OperatorType {
        BUYER(1), SELLER(2), SYSTEM(3), ADMIN(4);

        private final int code;

        OperatorType(int code) {
            this.code = code;
        }

        public int code() {
            return code;
        }

        public static OperatorType of(Integer code) {
            if (code != null) {
                for (OperatorType t : values()) {
                    if (t.code == code) {
                        return t;
                    }
                }
            }
            return SYSTEM;
        }
    }
}
