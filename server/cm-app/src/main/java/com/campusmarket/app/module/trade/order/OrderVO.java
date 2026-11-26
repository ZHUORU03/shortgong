package com.campusmarket.app.module.trade.order;

import com.campusmarket.app.module.trade.pay.PayVO;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单域响应体。字段名与接口说明书 §4.5 逐字对齐，改这里等于改契约。
 *
 * <p><b>三条不写在注释里就会有人破坏的约定</b>：
 * <ol>
 *   <li>{@code amounts.settleAmount} <b>永远不给买家</b>（哪怕 {@code null} 判断写错也不给）：
 *       卖家实收属他人财务信息；</li>
 *   <li>金额字段全部 {@code BigDecimal}，由 {@code JacksonConfig} 统一转 {@code "45.00"}；</li>
 *   <li>{@code countdown.remainSec} 用 {@code int}——全局 {@code Long→String} 会把计数变成字符串，
 *       这条已经踩过两次。</li>
 * </ol>
 */
public final class OrderVO {

    private OrderVO() {
    }

    // ---------------------------------------------------------------- O01 确认订单页

    /**
     * @param payExpireMinutes 支付时限（分钟），来自 {@code mk.order.pay.timeout.minutes}
     * @param totalAmount      买家实付 = 标价。**不含服务费**（向卖家收）
     */
    public record ConfirmInfo(ProductBrief product, DefaultContact defaultContact, String deliveryType,
                              String meetPlace, int payExpireMinutes, BigDecimal totalAmount) {
    }

    /**
     * @param condText 成色中文，服务端转好；前端不硬编码
     */
    public record ProductBrief(String id, String title, String cover, String condLevel,
                               String condText, BigDecimal price) {
    }

    /**
     * @param phone 当前用户自己的手机号（解密后明文）；用户没绑过手机号时为 {@code null}，
     *              前端让用户手填——O01 是买家填自己的联系方式，不是看卖家的
     */
    public record DefaultContact(String name, String phone) {
    }

    // ---------------------------------------------------------------- O02 创建订单 / O03 预支付

    /**
     * @param payExpireInSec 服务端算好的剩余秒数。**不让前端用本地时钟减**（手机时间可改）
     * @param payParams      预支付失败时为 {@code null}
     * @param payParamsError 预支付失败原因；成功时为 {@code null}。两者互斥
     */
    public record CreateResult(String orderId, String orderNo, String tradeStatus, BigDecimal totalAmount,
                               LocalDateTime payExpireAt, int payExpireInSec,
                               PayVO.PayParams payParams, String payParamsError) {
    }

    // ---------------------------------------------------------------- O04 支付结果查询

    public record PayStatusResult(boolean paid, String tradeStatus, LocalDateTime payTime) {
    }

    // ---------------------------------------------------------------- O05 列表

    /**
     * @param counterparty 对手方：我买到的显示卖家，我卖出的显示买家
     * @param countdown    倒计时；无倒计时的状态为 {@code null}
     * @param primaryAction 主按钮，服务端算
     */
    public record ListItem(String orderNo, String productId, String title, String cover,
                           BigDecimal totalAmount, String tradeStatus, String statusText,
                           Counterparty counterparty, LocalDateTime createdAt,
                           Countdown countdown, PrimaryAction primaryAction) {
    }

    public record Counterparty(String nickname, String avatar) {
    }

    /**
     * @param field {@code payExpire} / {@code autoConfirm}
     */
    public record Countdown(String field, int remainSec) {
    }

    /**
     * @param action 可点动作；{@code null} 表示只有文案没有按钮（如「等待卖家交付」）
     */
    public record PrimaryAction(String action, String text) {
    }

    public record ListResult(List<ListItem> list, String nextCursor, boolean hasMore) {
    }

    // ---------------------------------------------------------------- O06 详情

    /**
     * @param platformFee 买家侧按 {@code mk.fee.buyer.visible} 决定是否为 {@code null}
     * @param settleAmount 卖家实收；<b>买家侧恒为 {@code null}</b>
     * @param feeVisible   当前视角下服务费是否可见（卖家恒 true）
     * @param feeBearer    服务费承担方，开启买家侧展示时才返回，固定 {@code SELLER}
     */
    public record Amounts(BigDecimal totalAmount, BigDecimal platformFee, BigDecimal settleAmount,
                          boolean feeVisible, String feeBearer) {
    }

    /**
     * @param phone 支付前为 {@code null}（连带 {@code actions} 不含查看联系方式），支付后明文
     */
    public record Contact(String name, String phone, String phoneTail) {
    }

    public record ProductInfo(String id, String title, String cover, String condLevel, String condText) {
    }

    /**
     * @param images 卖家提交的交付凭证（档 5 才有数据，现在恒为空数组）
     */
    public record Proof(List<String> images, LocalDateTime deliverAt) {
    }

    /**
     * @param status 该节点进入的状态（前端据此画对勾）
     * @param text   服务端映射的人话文案
     */
    public record TimelineItem(String status, String text, LocalDateTime time) {
    }

    /**
     * @param deadline 截止时间（详情多给一个绝对时间，便于「还剩 3 天」这类文案）
     */
    public record CountdownDetail(String field, int remainSec, LocalDateTime deadline) {
    }

    /** 退款摘要（档 6 才有数据，现在恒为 {@code null}，字段位先留好，前端不用改结构） */
    public record RefundBrief(String refundNo, String status, String statusText, BigDecimal amount,
                              LocalDateTime createdAt) {
    }

    /**
     * 结算摘要。**只有卖家视角能看到**（买家侧恒为 {@code null}）。
     *
     * <p>字段严格按契约来，只有三个：状态、金额、到账时间。
     * 状态文案由前端按 {@code status} 映射（与列表里的 {@code statusText} 不同，
     * 详情页这里刻意不返回文案——契约没这个字段，多返回一个字段就等于多一处要维护的一致性）。
     */
    public record SettlementBrief(String status, BigDecimal amount, LocalDateTime arriveAt) {
    }

    public record Detail(String orderNo, String role, String tradeStatus, String statusText,
                         ProductInfo product, Amounts amounts, Contact contact,
                         Counterparty counterparty, String deliveryType, String meetPlace, String remark,
                         Proof proof, List<TimelineItem> timeline, CountdownDetail countdown,
                         List<String> actions, RefundBrief refund, SettlementBrief settlement,
                         LocalDateTime createdAt) {
    }

    // ---------------------------------------------------------------- O08 取消

    /**
     * @param productStatus 取消后商品回到的状态（{@code ON_SALE}），前端可直接刷新商品卡
     */
    public record CancelResult(String tradeStatus, String productStatus) {
    }

    // ---------------------------------------------------------------- O11 日志

    public record LogItem(String fromStatus, String toStatus, String operatorType,
                          String remark, LocalDateTime time) {
    }

    public record LogResult(List<LogItem> list) {
    }

    // ---------------------------------------------------------------- O07 查看联系方式

    /**
     * @param phone 对方手机号**完整明文**（仅此接口给完整值，且每次调用留痕）
     * @param name  对方称呼：买家看卖家昵称，卖家看买家填的联系人
     */
    public record ContactView(String phone, String name) {
    }

    // ---------------------------------------------------------------- O09 上传交付凭证

    /**
     * @param autoConfirmInSec 距自动确认收货的剩余秒数；前端跳秒，不用本地时钟算
     */
    public record ProofResult(String tradeStatus, LocalDateTime deliverAt,
                              LocalDateTime autoConfirmAt, int autoConfirmInSec) {
    }

    // ---------------------------------------------------------------- O10 确认收货

    /**
     * @param confirmType {@code MANUAL}（买家点）/ {@code AUTO}（72 小时到期）
     * @param settlement  结算结果；转账失败不影响本次调用成功，此时 status 是
     *                    {@code RETRYING}/{@code MANUAL}，前端展示「结算处理中」而不是报错
     */
    public record ConfirmResult(String tradeStatus, LocalDateTime finishAt, String confirmType,
                                SettlementBrief settlement) {
    }
}
