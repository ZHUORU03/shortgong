package com.campusmarket.app.module.trade.refund;

import com.campusmarket.app.module.market.product.ProductMapper;
import com.campusmarket.app.module.message.MessageMapper;
import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.module.trade.order.Order;
import com.campusmarket.app.module.trade.order.OrderLog;
import com.campusmarket.app.module.trade.order.OrderLogMapper;
import com.campusmarket.app.module.trade.order.OrderMapper;
import com.campusmarket.app.module.trade.order.TradeEnums;
import com.campusmarket.app.module.trade.pay.WxPayGateway;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.campusmarket.common.money.MoneyUtil;
import com.campusmarket.common.util.BizNoGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 退款编排：申请、详情、同意、拒绝、撤回、回调、超时自动同意。
 *
 * <h3>退款与确认收货的对称性</h3>
 * 确认收货是「买家点一下，钱开始流向卖家」；退款是「钱开始流回买家」。两者都要
 * 遵守同一条纪律：<b>本地状态先落、微信调用在事务外、失败不回滚</b>。差别在于：
 * <ul>
 *   <li>确认收货失败最多「钱晚到」；退款失败是「钱退不出去」，必须转仲裁/人工兜底；</li>
 *   <li>退款多了「卖家处理」这一环——不能买家一申请就退钱，否则卖家货还没回就没了钱。</li>
 * </ul>
 *
 * <h3>三条退款纪律</h3>
 * <ol>
 *   <li><b>只有卖家能同意/拒绝</b>（{@code REFUND_SELLER_ONLY}），买家只能申请/撤回；</li>
 *   <li><b>全额退款</b>（PRD 明确），不支持部分退款——半退会引入「退多少」的无限争议；</li>
 *   <li><b>退款到账只认微信回调</b>（{@code SUCCESS}），不因为「调用返回 200」就标记已退。</li>
 * </ol>
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    /** 系统自动退款（救援分支）的退款说明。≥5 字满足 {@code ct_refund.reason} 口径 */
    static final String SYSTEM_REFUND_REASON = "订单已关闭后收到支付，系统自动原路退回";

    private final RefundMapper refundMapper;
    private final OrderMapper orderMapper;
    private final OrderLogMapper orderLogMapper;
    private final ProductMapper productMapper;
    private final MessageMapper messageMapper;
    private final WxPayGateway gateway;
    private final ConfigService configService;
    private final TransactionTemplate txTemplate;

    public RefundService(RefundMapper refundMapper,
                         OrderMapper orderMapper,
                         OrderLogMapper orderLogMapper,
                         ProductMapper productMapper,
                         MessageMapper messageMapper,
                         WxPayGateway gateway,
                         ConfigService configService,
                         TransactionTemplate txTemplate) {
        this.refundMapper = refundMapper;
        this.orderMapper = orderMapper;
        this.orderLogMapper = orderLogMapper;
        this.productMapper = productMapper;
        this.messageMapper = messageMapper;
        this.gateway = gateway;
        this.configService = configService;
        this.txTemplate = txTemplate;
    }

    // ---------------------------------------------------------------- R01 申请退款

    /**
     * 买家申请退款。可退状态：{@code 待交付(1)} / {@code 待确认(2)}。
     *
     * <p>事务里做三件事：订单置退款中(5) → 插退款单（捕 1062 幂等）→ 写日志。
     * 顺序刻意是「先订单后退款单」：若先插退款单再改订单，中间失败会留下
     * 「有退款单但订单还在待交付」的孤儿单。
     */
    public RefundVO.ApplyResult apply(Long uid, String orderNo, RefundRequest.Apply request) {
        Order order = orderMapper.selectByNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!order.getBuyerId().equals(uid)) {
            // 卖家/路人不是「申请退款」的角色；卖家看到的是「处理退款」
            if (order.getSellerId().equals(uid)) {
                throw new BizException(ErrorCode.FORBIDDEN, "仅买家可申请退款");
            }
            throw new BizException(ErrorCode.ORDER_NOT_PARTICIPANT);
        }
        TradeEnums.Status status = TradeEnums.Status.of(order.getTradeStatus());
        if (status != TradeEnums.Status.WAIT_DELIVER && status != TradeEnums.Status.WAIT_CONFIRM) {
            if (status == TradeEnums.Status.REFUNDING || status == TradeEnums.Status.REFUNDED) {
                throw new BizException(ErrorCode.REFUND_ALREADY_EXISTS);
            }
            throw new BizException(ErrorCode.REFUND_NOT_ALLOWED);
        }

        ReasonType reasonType = ReasonType.parse(request.reasonType());
        String reason = validateReason(request.reason());
        List<String> evidence = normalizeEvidence(request.evidence());

        int handleHours = Math.max(1, configService.getInt("mk.refund.handle.hours", 48));
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireTime = now.plusHours(handleHours);

        Refund refund = new Refund();
        refund.setRefundNo(BizNoGenerator.refundNo());
        refund.setOrderId(order.getId());
        refund.setBuyerId(order.getBuyerId());
        refund.setSellerId(order.getSellerId());
        refund.setAmount(order.getTotalAmount());
        refund.setReasonType(reasonType.code());
        refund.setReason(reason);
        refund.setEvidence(toJsonArray(evidence));
        refund.setStatus(TradeEnums.RefundStatus.WAIT_SELLER.code());
        refund.setExpireTime(expireTime);

        try {
            txTemplate.executeWithoutResult(txStatus -> {
                if (orderMapper.casRefunding(order.getId()) == 0) {
                    throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
                }
                refundMapper.insert(refund);
                orderLogMapper.insert(OrderLog.of(order.getId(),
                        status, TradeEnums.Status.REFUNDING,
                        TradeEnums.OperatorType.BUYER, uid,
                        "申请退款：" + reasonType.text()));
            });
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.REFUND_ALREADY_EXISTS);
        }

        notifyQuietly(order.getSellerId(), "买家申请退款",
                "「" + order.getProductTitle() + "」买家申请退款，请及时处理", order.getId(), refund.getRefundNo());
        log.info("申请退款 orderNo={} refundNo={} reasonType={} amount={}",
                orderNo, refund.getRefundNo(), reasonType, order.getTotalAmount());
        return new RefundVO.ApplyResult(refund.getRefundNo(),
                TradeEnums.RefundStatus.WAIT_SELLER.apiName(),
                TradeEnums.RefundStatus.WAIT_SELLER.label(),
                refund.getAmount(), expireTime, remainSeconds(expireTime));
    }

    // ---------------------------------------------------------------- R02 详情

    /**
     * 退款详情。返回订单最近一笔退款单；无退款返回 {@code null}。
     *
     * <p>参与方（买卖双方）都能看；路人不暴露「这单有没有退款」。
     */
    public RefundVO.Detail detail(Long uid, String orderNo) {
        Order order = orderMapper.selectByNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!order.getBuyerId().equals(uid) && !order.getSellerId().equals(uid)) {
            throw new BizException(ErrorCode.ORDER_NOT_PARTICIPANT);
        }
        Refund refund = refundMapper.selectLatestByOrderId(order.getId());
        if (refund == null) {
            return null;
        }
        TradeEnums.RefundStatus status = TradeEnums.RefundStatus.of(refund.getStatus());
        return new RefundVO.Detail(
                refund.getRefundNo(), orderNo,
                status.apiName(), status.label(),
                refund.getAmount(), ReasonType.of(refund.getReasonType()).name(),
                refund.getReason(), parseJsonArray(refund.getEvidence()),
                nullToEmpty(refund.getRejectReason()),
                refund.getCreateTime(), refund.getExpireTime(),
                remainSeconds(refund.getExpireTime()), refund.getRefundTime());
    }

    // ---------------------------------------------------------------- R03 同意退款

    /**
     * 卖家同意退款：退款单 0→2，订单保持退款中(5)，立即调微信退款。
     *
     * <p>三段式：事务内「退款单 0→2 + 写日志」→ 事务外调微信退款 → 失败退回仲裁。
     * 同步返回「退款中」，到账以退款回调为准。
     */
    public RefundVO.ActionResult agree(Long uid, String refundNo) {
        Refund refund = requireRefund(refundNo);
        if (!refund.getSellerId().equals(uid)) {
            throw new BizException(ErrorCode.REFUND_SELLER_ONLY);
        }
        return agreeInternal(refund, TradeEnums.OperatorType.SELLER, uid, null);
    }

    /**
     * 管理端「仲裁支持买家」出账：语义上等价于客服代卖家点「同意」。
     *
     * <p>进仲裁的退款单只可能是「待仲裁(1)」（卖家拒绝 0→1 转来），所以管理端 CAS 是
     * {@code 1→2 并写仲裁三件套}（{@link RefundMapper#casAgreeByAdmin}），与卖家同意的
     * {@code 0→2} 不同——但出账、幂等、失败降级口径完全复用同一条链路。
     * 调用方（{@code AdminOpsService.arbitrateRefund}）负责数据范围校验与操作留痕。
     */
    public RefundVO.ActionResult agreeByAdmin(String refundNo, Long adminId, String arbitrateRemark) {
        Refund refund = requireRefund(refundNo);
        return agreeInternal(refund, TradeEnums.OperatorType.ADMIN, adminId, arbitrateRemark);
    }

    /**
     * 「同意退款」公共链路：卖家同意与仲裁支持买家共用（出账/幂等/降级同一口径）。
     *
     * <p>状态门禁按操作者区分：
     * <ul>
     *   <li><b>卖家</b>：只允许「待卖家处理(0)」→ {@link RefundMapper#casAgree}
     *       （已转仲裁的单卖家无权自行同意，否则绕过仲裁）；</li>
     *   <li><b>客服</b>：允许「待仲裁(1)」→ {@link RefundMapper#casAgreeByAdmin}
     *       （写仲裁三件套），兜底也接受 0（防御性，正常仲裁单都是 1）。</li>
     * </ul>
     * 后续动作一致：事务内 CAS + 订单日志 → 事务外调微信退款 → 失败转仲裁。
     */
    private RefundVO.ActionResult agreeInternal(Refund refund, TradeEnums.OperatorType operator,
                                                Long operatorId, String arbitrateRemark) {
        String refundNo = refund.getRefundNo();
        TradeEnums.RefundStatus status = TradeEnums.RefundStatus.of(refund.getStatus());
        if (status == TradeEnums.RefundStatus.REFUNDING) {
            // 幂等：重复同意（弱网重试/仲裁与回调赛跑）直接返回当前状态
            return new RefundVO.ActionResult(status.apiName(), status.label());
        }
        if (status == TradeEnums.RefundStatus.REFUNDED) {
            return new RefundVO.ActionResult(status.apiName(), status.label());
        }
        boolean admin = operator == TradeEnums.OperatorType.ADMIN;
        if (admin) {
            if (status != TradeEnums.RefundStatus.WAIT_ARBITRATE
                    && status != TradeEnums.RefundStatus.WAIT_SELLER) {
                // 已驳回 / 已撤回：仲裁不能再推进退款
                throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
            }
            // 仲裁接管：当前态(0/1)→2，同时写仲裁备注/时间/操作人（仲裁三件套与状态同事务落库）
            if (refundMapper.casAgreeByAdmin(refund.getId(), status.code(),
                    operatorId, arbitrateRemark == null ? "" : arbitrateRemark) == 0) {
                throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
            }
        } else {
            if (status != TradeEnums.RefundStatus.WAIT_SELLER) {
                // 已转仲裁 / 已驳回 / 已撤回：卖家不能再同意
                throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
            }
            if (refundMapper.casAgree(refund.getId()) == 0) {
                throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
            }
        }
        Order order = orderMapper.selectById(refund.getOrderId());
        orderLogMapper.insert(OrderLog.of(refund.getOrderId(),
                TradeEnums.Status.REFUNDING, TradeEnums.Status.REFUNDING,
                operator, operatorId,
                admin ? "客服仲裁支持买家，发起退款" : "卖家同意退款"));

        // 事务外调微信退款。失败只把退款单退回仲裁，不回滚「同意」这个事实
        try {
            String reason = order == null ? "校园集市订单退款" : "校园集市订单退款-" + order.getProductTitle();
            gateway.refund(order.getOrderNo(), refundNo, refund.getAmount(), reason);
        } catch (BizException e) {
            String code = e.getPayload() instanceof String s ? s : "";
            log.error("微信退款发起失败 refundNo={} operator={} code={} msg={}",
                    refundNo, operator, code, e.getMessage());
            // 仲裁三件套在 CAS 时已落库；这里只把状态退回待仲裁（reject_reason 记失败码）
            refundMapper.casBackToArbitrate(refund.getId(), "退款发起失败，已转客服处理：" + code);
            notifyQuietly(refund.getBuyerId(), "退款处理中",
                    "退款发起遇到问题，已转客服处理，请留意站内消息", refund.getOrderId(), refundNo);
            return new RefundVO.ActionResult(TradeEnums.RefundStatus.WAIT_ARBITRATE.apiName(),
                    TradeEnums.RefundStatus.WAIT_ARBITRATE.label());
        } catch (RuntimeException e) {
            log.error("微信退款发起异常 refundNo={} operator={}", refundNo, operator, e);
            refundMapper.casBackToArbitrate(refund.getId(), "退款发起异常，已转客服处理");
            return new RefundVO.ActionResult(TradeEnums.RefundStatus.WAIT_ARBITRATE.apiName(),
                    TradeEnums.RefundStatus.WAIT_ARBITRATE.label());
        }

        notifyQuietly(refund.getBuyerId(), "退款处理中",
                (admin ? "客服已介入并同意" : "卖家已同意")
                        + "退款，金额将原路退回，请留意到账", refund.getOrderId(), refundNo);
        log.info("同意退款（{}） refundNo={} amount={}", operator, refundNo, refund.getAmount());
        return new RefundVO.ActionResult(TradeEnums.RefundStatus.REFUNDING.apiName(),
                TradeEnums.RefundStatus.REFUNDING.label());
    }

    /**
     * {@code applyPaid} 事务的结果：状态是否推进 + 待出账的退款单。
     *
     * @param refund 救援分支新建的退款单；{@code null} 表示普通支付成功（无需退款出账）。
     *               调用方仅在 refund 非空时去触发微信退款（HTTP 不进事务）
     * @param order  推进后重读的订单快照（出账时拼退款原因用）
     */
    public record PayApplied(boolean applied, Refund refund, Order order) {

        /** 重复回调：状态未推进 */
        public static PayApplied notApplied() {
            return new PayApplied(false, null, null);
        }

        /** 普通支付成功（订单 0→1），无需退款出账 */
        public static PayApplied plain(Order order) {
            return new PayApplied(true, null, order);
        }

        /** 救援分支：订单 4→5；{@code refund} 可能为 null（已有并发处理中退款，需人工核实） */
        public static PayApplied rescue(Order order, Refund refund) {
            return new PayApplied(true, refund, order);
        }
    }

    // ---------------------------------------------------------------- 系统退款（救援分支）

    /**
     * 系统级退款：给「订单已关闭（{@code trade_status=4}）后才收到支付」的救援分支建退款单。
     *
     * <p>调用方是 {@code PayService.applyPaid} 的 {@code casPaidAfterCancel} 成功路径：
     * 钱已经收了、订单已经关了，唯一正确的去向是原路退回。没有这一步，订单会永久卡在
     * 「退款中(5)」而 {@code ct_refund} 里没有任何单据，买家资金滞留且无处可查。
     *
     * <p>与 {@link #apply} 的差异（为什么不复用）：{@code apply} 只接受待交付/待确认状态、
     * 退款单从「待卖家处理(0)」起步（要给卖家拒绝权）；救援分支订单已关闭、无人可处理，
     * 退款单必须直接从「退款中(2)」起步并立即出账，跳过卖家环节。
     *
     * <p>幂等闸：退款单撞 {@code uk_order_active} 唯一键（已有并发处理中退款）时静默返回
     * {@code null}，调用方打日志即可——这属于「被别人处理过了」的正常竞态。
     *
     * <p><b>必须在调用方事务内调用</b>（{@code PayService.applyPaid} 的救援分支已保证）：
     * 这里刻意不再包 {@code TransactionTemplate}——参与型事务内捕获 DuplicateKeyException
     * 会把外层事务标记 rollback-only，提交时炸 {@code UnexpectedRollbackException}，
     * 反而把「已收到钱」的救援事务一起回滚。MySQL 的重复键错误不会使事务失效，直接捕获是安全的。
     *
     * <p><b>不释放商品</b>：救援分支收到支付时商品可能已被卖家重新上架卖给他人，
     * 此时把商品放回「交易中」反而制造矛盾，维持现状由人工核实（与 P2-1 口径一致）。
     *
     * <p>微信出账在事务外由调用方执行（参考 {@link #agree} 的三段式纪律：
     * 本地状态先落、微信调用在事务外、失败不回滚）。
     *
     * @return 刚创建的退款单；已有并发处理中的退款时返回 {@code null}
     */
    public Refund createSystemRefund(Order order) {
        final Refund refund = new Refund();
        refund.setRefundNo(BizNoGenerator.refundNo());
        refund.setOrderId(order.getId());
        refund.setBuyerId(order.getBuyerId());
        refund.setSellerId(order.getSellerId());
        refund.setAmount(order.getTotalAmount());
        refund.setReasonType(ReasonType.OTHER.code());
        refund.setReason(SYSTEM_REFUND_REASON);
        refund.setEvidence(toJsonArray(List.of()));
        refund.setStatus(TradeEnums.RefundStatus.REFUNDING.code());
        // expire_time 列 NOT NULL：本单不经「卖家处理」环节，借 48h 窗口表达
        // 「退款单到达 48h 仍未到账则值得人工看一眼」的兜底语义（回调失联场景）
        refund.setExpireTime(LocalDateTime.now().plusHours(Math.max(1, configService.getInt("mk.refund.handle.hours", 48))));

        try {
            // 直接参与调用方事务（不另开 TransactionTemplate，理由见方法注释）；
            // 订单 4→5 已由 PayService.casPaidAfterCancel 在同一事务内完成，这里只管退款单
            refundMapper.insert(refund);
        } catch (DuplicateKeyException e) {
            log.info("订单已存在处理中退款，跳过系统退款单 orderId={} refundNo={}",
                    order.getId(), refund.getRefundNo());
            return null;
        }
        orderLogMapper.insert(OrderLog.of(order.getId(),
                TradeEnums.Status.CANCELED, TradeEnums.Status.REFUNDING,
                TradeEnums.OperatorType.SYSTEM, null, "订单已关闭后收到支付，系统自动原路退回"));
        log.info("系统自动退款单已创建 refundNo={} orderId={} amount={}",
                refund.getRefundNo(), order.getId(), refund.getAmount());
        return refund;
    }

    /**
     * 触发微信退款（救援分支专用，事务外调用）。**失败不抛**：
     * 退款单已落库（REFUNDING），失败只留 ERROR 日志，由人工/后续对账兜底，
     * 绝不能因微信侧瞬时故障把「已收到钱」这个事实回滚掉。
     *
     * <p>降级口径与 {@link #agree} 不同：agree 失败会 {@code casBackToArbitrate}（有卖家/客服环节可退），
     * 救援单没有处理人，退回仲裁只是换个地方挂起，所以维持 REFUNDING 并告警。
     *
     * @return 是否成功发起（false = 已降级为人工处理）
     */
    public boolean dispatchWechatRefund(Refund refund, Order order) {
        try {
            String reason = order == null || order.getProductTitle() == null
                    ? "校园集市订单退款" : "校园集市订单退款-" + order.getProductTitle();
            gateway.refund(order == null ? "" : order.getOrderNo(),
                    refund.getRefundNo(), refund.getAmount(), reason);
            return true;
        } catch (BizException e) {
            String code = e.getPayload() instanceof String s ? s : "";
            log.error("微信退款发起失败（退款单保留退款中，需人工处理） refundNo={} code={} msg={} action=MANUAL_REQUIRED",
                    refund.getRefundNo(), code, e.getMessage());
            return false;
        } catch (RuntimeException e) {
            log.error("微信退款发起异常（退款单保留退款中，需人工处理） refundNo={} action=MANUAL_REQUIRED",
                    refund.getRefundNo(), e);
            return false;
        }
    }

    // ---------------------------------------------------------------- R04 拒绝退款

    /**
     * 卖家拒绝退款：退款单 0→1（待仲裁），订单保持退款中(5)。
     *
     * <p>拒绝不终结退款，而是交给客服仲裁——买家有异议不能让卖家单方面定生死。
     */
    public RefundVO.ActionResult reject(Long uid, String refundNo, String rejectReason) {
        Refund refund = requireRefund(refundNo);
        if (!refund.getSellerId().equals(uid)) {
            throw new BizException(ErrorCode.REFUND_SELLER_ONLY);
        }
        TradeEnums.RefundStatus status = TradeEnums.RefundStatus.of(refund.getStatus());
        if (status != TradeEnums.RefundStatus.WAIT_SELLER) {
            throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
        }
        String reason = validateReason(rejectReason);
        if (refundMapper.casReject(refund.getId(), reason) == 0) {
            throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
        }
        orderLogMapper.insert(OrderLog.of(refund.getOrderId(),
                TradeEnums.Status.REFUNDING, TradeEnums.Status.REFUNDING,
                TradeEnums.OperatorType.SELLER, uid, "卖家拒绝退款，转客服仲裁"));
        notifyQuietly(refund.getBuyerId(), "退款转客服仲裁",
                "卖家拒绝了退款申请，已转客服仲裁，请留意站内消息", refund.getOrderId(), refundNo);
        log.info("卖家拒绝退款 refundNo={} reason={}", refundNo, reason);
        return new RefundVO.ActionResult(TradeEnums.RefundStatus.WAIT_ARBITRATE.apiName(),
                TradeEnums.RefundStatus.WAIT_ARBITRATE.label());
    }

    // ---------------------------------------------------------------- R05 撤回退款

    /**
     * 买家撤回退款。仅 {@code 待卖家处理} / {@code 待仲裁} 可撤回。
     *
     * <p>撤回后订单回到退款前状态（按 {@code deliver_time} 判待交付/待确认），
     * 退款单置「已撤回」。这是买家改主意了：货还在卖家那，交易继续。
     */
    public RefundVO.WithdrawResult withdraw(Long uid, String refundNo) {
        Refund refund = requireRefund(refundNo);
        if (!refund.getBuyerId().equals(uid)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅买家可撤回退款");
        }
        TradeEnums.RefundStatus status = TradeEnums.RefundStatus.of(refund.getStatus());
        if (status != TradeEnums.RefundStatus.WAIT_SELLER && status != TradeEnums.RefundStatus.WAIT_ARBITRATE) {
            throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
        }

        txTemplate.executeWithoutResult(txStatus -> {
            if (refundMapper.casWithdraw(refund.getId()) == 0) {
                throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
            }
            if (orderMapper.casWithdrawRefund(refund.getOrderId()) == 0) {
                throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
            }
            orderLogMapper.insert(OrderLog.of(refund.getOrderId(),
                    TradeEnums.Status.REFUNDING, TradeEnums.Status.of(
                            orderMapper.selectById(refund.getOrderId()).getTradeStatus()),
                    TradeEnums.OperatorType.BUYER, uid, "买家撤回退款"));
        });

        Order order = orderMapper.selectById(refund.getOrderId());
        TradeEnums.Status tradeStatus = TradeEnums.Status.of(order.getTradeStatus());
        notifyQuietly(refund.getSellerId(), "买家撤回退款",
                "买家撤回了退款申请，交易继续", refund.getOrderId(), refundNo);
        log.info("买家撤回退款 refundNo={} orderBackTo={}", refundNo, tradeStatus);
        return new RefundVO.WithdrawResult(TradeEnums.RefundStatus.WITHDRAWN.apiName(), tradeStatus.name());
    }

    // ---------------------------------------------------------------- 管理端仲裁（驳回）与重试

    /**
     * 管理端「仲裁支持卖家」：退款单 → 已驳回(4)，订单从退款中(5)退回交付前状态，
     * 商品从交易中放回在售。
     *
     * <p><b>为什么不只改退款单</b>：仲裁支持卖家意味着「这笔交易继续」，订单若永远停在
     * 退款中(5)，买家无法确认收货、卖家无法结算——这就是仲裁双死锁的另一半。
     *
     * <p>回写口径与买家撤回（{@link #withdraw}）一致：
     * 订单回退状态由 {@code deliver_time} 决定（未交付→待交付、已交付→待确认），
     * {@code pay_status} 恢复 1（钱还在平台）。先 CAS 退款单 1→4 抢占，
     * 0 行说明状态已变（回调/撤回/另一位仲裁员已处理），静默返回 false 由调用方提示刷新。
     *
     * @return true = 仲裁生效；false = 退款单状态已被并发修改（幂等：什么都不改）
     */
    public boolean dismissByAdmin(String refundNo, Long adminId, String remark) {
        Refund refund = requireRefund(refundNo);
        TradeEnums.RefundStatus status = TradeEnums.RefundStatus.of(refund.getStatus());
        if (status != TradeEnums.RefundStatus.WAIT_ARBITRATE) {
            throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
        }
        Boolean applied = txTemplate.execute(txStatus -> {
            if (refundMapper.casRefundRejected(refund.getId()) == 0) {
                return false; // 已被并发动作处理（真实回调/撤回/另一位仲裁员），不覆盖
            }
            refundMapper.markArbitrateByRefundNo(refundNo, adminId, remark);
            // 订单退款中(5) → 待交付/待确认（退款单驳回后不再占用 uk_order_active）
            if (orderMapper.casWithdrawRefund(refund.getOrderId()) > 0) {
                Order order = orderMapper.selectById(refund.getOrderId());
                if (order != null) {
                    productMapper.casReleaseToOnSale(order.getProductId());
                }
                orderLogMapper.insert(OrderLog.of(refund.getOrderId(),
                        TradeEnums.Status.REFUNDING,
                        TradeEnums.Status.of(order == null ? null : order.getTradeStatus()),
                        TradeEnums.OperatorType.ADMIN, adminId, "客服仲裁支持卖家，交易继续：" + remark));
            }
            return true;
        });
        return Boolean.TRUE.equals(applied);
    }

    /**
     * 管理端「退款失败重试」：先查微信侧真实状态，再决定推进还是置回仲裁。
     *
     * <p><b>为什么不能直接把 2 改回 1</b>：退款单「退款中」只说明本地没收到回调，
     * 微信侧可能已经退款成功——盲目回退会让后续回调在 2 之外的态上落空
     * （{@code casRefunded} WHERE status=2 影响 0 行被静默丢弃），单子卡死且资金去向不明。
     * 重试前必须以微信查单结果为准。
     *
     * <p>处置映射（与回调 {@link #handleNotify} 同口径，不引入新状态）：
     * <ul>
     *   <li>{@code SUCCESS} → 按到账推进（本地 CAS 幂等，0 行说明回调已处理）；</li>
     *   <li>{@code PROCESSING}/{@code UNKNOWN} → 不动，退款仍在途，等回调或兜底扫描；</li>
     *   <li>{@code CLOSED}/{@code ABNORMAL}（失败终态）→ 待仲裁，客服核查后重新发起；</li>
     *   <li>查单失败 → 待仲裁并注明原因（对齐「重试转仲裁」的人工兜底口径）。</li>
     * </ul>
     *
     * @return 重试后的退款单状态码（3=已退款 2=退款中(在途) 1=待仲裁）
     */
    public int retryFromRefunding(String refundNo, String remark) {
        Refund refund = requireRefund(refundNo);
        if (TradeEnums.RefundStatus.of(refund.getStatus()) != TradeEnums.RefundStatus.REFUNDING) {
            throw new BizException(ErrorCode.REFUND_STATUS_ILLEGAL);
        }
        WxPayGateway.RefundQuery query;
        try {
            query = gateway.queryRefund(refundNo);
        } catch (BizException e) {
            log.error("退款重试前查单失败 refundNo={} msg={}", refundNo, e.getMessage());
            // 查不到/查失败不能当「微信侧无退款」处理（钱在途时回退=后续回调落空）：
            // 置回待仲裁，客服用资金账单核实微信侧状态后再处置
            return backToArbitrateOnRetry(refund,
                    (remark == null || remark.isBlank() ? "重试" : remark) + "：查单失败，人工核实微信侧状态");
        }
        if (query.isSuccess()) {
            // 微信侧已成功：按回调语义推进（本地 CAS 幂等；0 行 = 真实回调已处理过）
            applyRefunded(refund, query.refundId(), parseSuccessTime(query.successTime()));
            return TradeEnums.RefundStatus.REFUNDED.code();
        }
        if ("PROCESSING".equals(query.state()) || "UNKNOWN".equals(query.state())) {
            // 退款在途：不动状态，等回调或兜底扫描下一轮
            return TradeEnums.RefundStatus.REFUNDING.code();
        }
        // CLOSED / ABNORMAL：微信侧失败终态，置回待仲裁由客服处置
        return backToArbitrateOnRetry(refund,
                (remark == null || remark.isBlank() ? "重试" : remark)
                        + "：微信侧退款状态 " + query.state() + "，请核查后重新发起");
    }

    /** 重试路径的「2→1 转仲裁」收口：CAS 失败说明并发已改态，回读当前态返回 */
    private int backToArbitrateOnRetry(Refund refund, String reason) {
        if (refundMapper.casBackToArbitrate(refund.getId(), reason) > 0) {
            return TradeEnums.RefundStatus.WAIT_ARBITRATE.code();
        }
        Refund fresh = refundMapper.selectByRefundNo(refund.getRefundNo());
        return fresh == null ? TradeEnums.RefundStatus.REFUNDING.code()
                : TradeEnums.RefundStatus.of(fresh.getStatus()).code();
    }

    // ---------------------------------------------------------------- 退款兜底对账（定时任务）

    /**
     * 扫描「退款中超时未到账」的退款单并主动查微信推进。
     *
     * <p>回调会丢（网络故障/证书过期/服务重启），本地 status=2 没有任何扫描的话，
     * 单子会永久卡在「退款中」。这是交易域最后一块兜底拼图
     * （超时关单/自动确认收货/结算重试都有对应任务，唯独退款没有）。
     *
     * <p>与真实回调并发完全幂等：两条路径的每一步都是 CAS（退款单 2→3、订单 5→6、商品 2→0），
     * 谁先抢到谁生效，后到的影响 0 行直接忽略。单笔查询异常只记日志跳过，本轮不重试。
     *
     * @return 本轮有推进动作的单数（到账/转仲裁）
     */
    public int syncStaleRefundingBatch(int limit) {
        int staleMinutes = Math.max(1, configService.getInt("mk.refund.stale.minutes", 30));
        LocalDateTime threshold = LocalDateTime.now().minusMinutes(staleMinutes);
        List<Refund> stale = refundMapper.selectStaleRefunding(threshold, limit);
        if (stale.isEmpty()) {
            return 0;
        }
        int handled = 0;
        for (Refund refund : stale) {
            try {
                if (reconcileRefunding(refund)) {
                    handled++;
                }
            } catch (RuntimeException e) {
                // 查询/网络异常：记日志跳过，下一轮再试（别让一张单的故障拖垮整批）
                log.error("退款兜底对账单笔失败 refundNo={}", refund.getRefundNo(), e);
            }
        }
        return handled;
    }

    /**
     * 单笔退款中对账：查微信真实状态并推进。
     *
     * <p>查单抛异常 → 向上层传播（调用方逐单捕获记日志，跳过本轮）。
     *
     * @return true = 本轮有推进动作（到账或转仲裁）
     */
    private boolean reconcileRefunding(Refund refund) {
        if (TradeEnums.RefundStatus.of(refund.getStatus()) != TradeEnums.RefundStatus.REFUNDING) {
            return false; // 扫描与推进之间状态已被改（回调/人工），跳过
        }
        WxPayGateway.RefundQuery query = gateway.queryRefund(refund.getRefundNo());
        if (query.isSuccess()) {
            applyRefunded(refund, query.refundId(), parseSuccessTime(query.successTime()));
            return true;
        }
        if ("PROCESSING".equals(query.state()) || "UNKNOWN".equals(query.state())) {
            return false; // 退款在途：等下一轮
        }
        // CLOSED / ABNORMAL：微信侧失败终态 → 置回待仲裁（对齐现有降级口径，不引入新状态）
        if (refundMapper.casBackToArbitrate(refund.getId(),
                "兜底对账：微信侧退款状态 " + query.state() + "，请核查后重新发起") > 0) {
            log.warn("退款兜底对账转仲裁 refundNo={} wxState={} action=MANUAL_REQUIRED",
                    refund.getRefundNo(), query.state());
            notifyQuietly(refund.getBuyerId(), "退款处理中",
                    "退款出现异常已转客服处理，请留意站内消息", refund.getOrderId(), refund.getRefundNo());
            return true;
        }
        return false;
    }

    /**
     * 「退款到账」的推进逻辑——微信回调（{@link #handleNotify}）与兜底查单
     * （{@link #syncStaleRefundingBatch}）共用这唯一一份。
     *
     * <p>每一步都 CAS：退款单 2→3、订单 5→6、商品 2→0。与真实回调并发时
     * 后到方全部影响 0 行，按「已处理」静默返回（不重复发通知、不重复写日志）。
     *
     * @return true = 本调用实际推进了状态；false = 已被并发方处理（幂等忽略）
     */
    private boolean applyRefunded(Refund refund, String wxRefundId, LocalDateTime refundTime) {
        Boolean applied = txTemplate.execute(txStatus -> {
            // 带快照 update_time 的乐观锁：扫描后被人工/回调动过就让位，不用旧查询结果覆盖新事实
            if (refundMapper.casRefundedIfStale(refund.getId(), wxRefundId, refundTime,
                    refund.getUpdateTime()) == 0) {
                return false; // 已到账过（真实回调先到），幂等
            }
            orderMapper.casRefunded(refund.getOrderId());
            // 商品若仍在「交易中」放回在售；已售出/已下架则不动（可能已确认收货）
            Order order = orderMapper.selectById(refund.getOrderId());
            if (order != null) {
                productMapper.casReleaseToOnSale(order.getProductId());
            }
            orderLogMapper.insert(OrderLog.of(refund.getOrderId(),
                    TradeEnums.Status.REFUNDING, TradeEnums.Status.REFUNDED,
                    TradeEnums.OperatorType.SYSTEM, null, "退款到账"));
            return true;
        });
        if (!Boolean.TRUE.equals(applied)) {
            return false;
        }
        notifyQuietly(refund.getBuyerId(), "退款到账",
                "¥" + MoneyUtil.toPlain(refund.getAmount()) + " 已原路退回，请查收",
                refund.getOrderId(), refund.getRefundNo());
        notifyQuietly(refund.getSellerId(), "退款已到账",
                "订单退款已完成", refund.getOrderId(), refund.getRefundNo());
        log.info("退款到账 refundNo={} refundId={} amount={} source=reconcile",
                refund.getRefundNo(), wxRefundId, refund.getAmount());
        return true;
    }

    // ---------------------------------------------------------------- 退款回调

    /**
     * 微信退款回调（PY02）。
     *
     * @return 是否需要微信重推
     */
    public boolean handleNotify(String serial, String nonce, String signature,
                                String signType, String timestamp, String body) {
        WxPayGateway.RefundNotify notify = gateway.parseRefundNotify(serial, nonce, signature, signType, timestamp, body);
        Refund refund = refundMapper.selectByRefundNo(notify.outRefundNo());
        if (refund == null) {
            log.error("退款回调找不到退款单 outRefundNo={} refundId={}", notify.outRefundNo(), notify.refundId());
            return true;
        }
        if (!notify.isSuccess()) {
            // CLOSED / PROCESSING / ABNORMAL：非成功不推进到「已退款」
            log.info("退款回调非成功状态，忽略 outRefundNo={} state={}", notify.outRefundNo(), notify.state());
            return false;
        }
        // 金额核对：微信说的分 vs 本地金额。不等属于资金事故，必须人工
        int expectFen = toFen(refund.getAmount());
        if (notify.refundFen() > 0 && expectFen > 0 && notify.refundFen() != expectFen) {
            log.error("退款回调金额不符 outRefundNo={} wx={}分 local={}分 action=MANUAL_REQUIRED",
                    notify.outRefundNo(), notify.refundFen(), expectFen);
            return false;
        }
        LocalDateTime refundTime = parseSuccessTime(notify.successTime());
        // 推进逻辑与兜底查单共用 applyRefunded（全 CAS，回调/查单并发幂等）
        applyRefunded(refund, notify.refundId(), refundTime);
        return false;
    }

    // ---------------------------------------------------------------- 超时自动同意（定时任务入口）

    /**
     * 扫描并自动同意「卖家 48 小时未处理」的退款单。
     *
     * <p>卖家一直不点「同意/拒绝」，买家不能永远卡在「待卖家处理」。默认同意，
     * 让钱退给买家，这是对买家最友好的兜底（卖家 48h 都不处理，多半是不想要了）。
     */
    public int autoAgreeBatch(int limit) {
        List<Refund> due = refundMapper.selectDueAutoAgree(LocalDateTime.now(), limit);
        int agreed = 0;
        for (Refund refund : due) {
            try {
                if (refundMapper.casAgree(refund.getId()) > 0) {
                    agree(refund.getSellerId(), refund.getRefundNo());
                    agreed++;
                }
            } catch (BizException e) {
                log.info("超时自动同意跳过 refundNo={} msg={}", refund.getRefundNo(), e.getMessage());
            } catch (RuntimeException e) {
                log.error("超时自动同意失败 refundNo={}", refund.getRefundNo(), e);
            }
        }
        return agreed;
    }

    // ---------------------------------------------------------------- 内部

    private Refund requireRefund(String refundNo) {
        Refund refund = refundMapper.selectByRefundNo(refundNo);
        if (refund == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "退款单不存在");
        }
        return refund;
    }

    /** 退款说明 ≥5 字 ≤300 字 */
    private static String validateReason(String reason) {
        if (reason == null) {
            throw BizException.paramInvalid("请填写说明");
        }
        String value = reason.trim();
        if (value.length() < 5) {
            throw BizException.paramInvalid("说明至少 5 个字");
        }
        if (value.length() > 300) {
            throw BizException.paramInvalid("说明不能超过 300 字");
        }
        return value;
    }

    /** 证据图 0-3 张，URL 形态与订单凭证一致（站内路径或 http(s)） */
    static List<String> normalizeEvidence(List<String> images) {
        if (images == null || images.isEmpty()) {
            return List.of();
        }
        if (images.size() > 3) {
            throw new BizException(ErrorCode.PARAM_INVALID, "凭证图最多 3 张");
        }
        List<String> normalized = new ArrayList<>(images.size());
        for (String raw : images) {
            String url = raw == null ? "" : raw.trim();
            if (url.isEmpty() || url.length() > 255
                    || !(url.startsWith("/") || url.startsWith("https://") || url.startsWith("http://"))) {
                throw new BizException(ErrorCode.PARAM_INVALID, "凭证图片地址不合法");
            }
            normalized.add(url);
        }
        return normalized;
    }

    private static int remainSeconds(LocalDateTime deadline) {
        if (deadline == null) {
            return 0;
        }
        return (int) Math.max(0, Duration.between(LocalDateTime.now(), deadline).getSeconds());
    }

    private static int toFen(BigDecimal yuan) {
        try {
            return MoneyUtil.toFen(yuan);
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    private static LocalDateTime parseSuccessTime(String value) {
        if (value == null || value.isBlank()) {
            return LocalDateTime.now();
        }
        try {
            return LocalDateTime.ofInstant(java.time.OffsetDateTime.parse(value).toInstant(),
                    java.time.ZoneId.of("Asia/Shanghai"));
        } catch (RuntimeException e) {
            return LocalDateTime.now();
        }
    }

    /** JSON 数组 <-> List<String>。证据图是字符串数组，直接存 JSON 文本 */
    private static String toJsonArray(List<String> items) {
        if (items == null || items.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(items.get(i).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
        return sb.append(']').toString();
    }

    private static List<String> parseJsonArray(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return List.of();
        }
        try {
            return com.campusmarket.app.module.trade.refund.JsonArrays.parse(json);
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private void notifyQuietly(Long userId, String title, String content, Long orderId, String refundNo) {
        try {
            messageMapper.trade(userId, title, content, "REFUND", orderId);
        } catch (RuntimeException e) {
            log.warn("退款消息写入失败（忽略） refundNo={} title={}", refundNo, title, e);
        }
    }

    /**
     * 退款原因类型（{@code ct_refund.reason_type}）。
     */
    public enum ReasonType {
        NOT_DELIVERED(1, "卖家未交付"),
        MISMATCH(2, "与描述不符"),
        DAMAGED(3, "商品损坏"),
        OTHER(4, "其他");

        private final int code;
        private final String text;

        ReasonType(int code, String text) {
            this.code = code;
            this.text = text;
        }

        public int code() {
            return code;
        }

        public String text() {
            return text;
        }

        public static ReasonType parse(String name) {
            if (name == null || name.isBlank()) {
                throw BizException.paramInvalid("请选择退款原因");
            }
            try {
                return valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw BizException.paramInvalid("退款原因取值不合法");
            }
        }

        public static ReasonType of(Integer code) {
            if (code != null) {
                for (ReasonType t : values()) {
                    if (t.code == code) {
                        return t;
                    }
                }
            }
            return OTHER;
        }
    }
}
