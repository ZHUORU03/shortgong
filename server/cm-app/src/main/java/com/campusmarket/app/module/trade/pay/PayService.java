package com.campusmarket.app.module.trade.pay;

import com.campusmarket.app.module.message.MessageMapper;
import com.campusmarket.app.module.market.product.ProductMapper;
import com.campusmarket.app.module.system.user.User;
import com.campusmarket.app.module.system.user.UserMapper;
import com.campusmarket.app.module.trade.order.Order;
import com.campusmarket.app.module.trade.order.OrderLog;
import com.campusmarket.app.module.trade.order.OrderLogMapper;
import com.campusmarket.app.module.trade.order.OrderMapper;
import com.campusmarket.app.module.trade.order.TradeEnums;
import com.campusmarket.app.module.trade.refund.Refund;
import com.campusmarket.app.module.trade.refund.RefundService;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.campusmarket.common.money.MoneyUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

/**
 * 支付编排：预支付、查单补偿、支付回调。
 *
 * <p><b>为什么这里直接操作订单 Mapper，而不调 OrderService</b>：
 * OrderService 创建订单后需要预支付（→ 依赖本类），本类处理回调又要改订单状态（→ 依赖 OrderService），
 * 两个方向一依赖就是循环。真正共享的是「状态机」而不是「业务编排」，
 * 所以状态推进用 Mapper 的 CAS + 写 {@code ct_order_log} 表达，两边各写各的编排。
 *
 * <h3>回调的三道闸</h3>
 * <ol>
 *   <li><b>验签</b>：公钥验 {@code Wechatpay-Signature}，失败 {@code 3103}，不解析报文；</li>
 *   <li><b>金额核对</b>：微信说的分 vs 本地 {@code ct_payment.amount} × 100，不等只告警不改状态；</li>
 *   <li><b>CAS</b>：{@code ct_payment.status 0→1} 与 {@code ct_order.trade_status 0→1}，
 *       影响 0 行即「已处理」，直接回成功让微信停止重推。</li>
 * </ol>
 */
@Service
public class PayService {

    private static final Logger log = LoggerFactory.getLogger(PayService.class);

    /** 查单节流：同一订单每分钟最多问微信 10 次。前端策略是「付完立刻查 1 次 + 2 秒后 1 次」，够用 */
    private static final int PROBE_LIMIT_PER_MINUTE = 10;
    private static final String PROBE_KEY = "mk:pay:probe:";

    private final WxPayGateway gateway;
    private final OrderMapper orderMapper;
    private final OrderLogMapper orderLogMapper;
    private final PaymentMapper paymentMapper;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final ProductMapper productMapper;
    private final StringRedisTemplate redis;
    private final TransactionTemplate txTemplate;
    /**
     * {@code @Lazy} 防御性切断潜在构造环：退款域依赖支付域的 {@code WxPayGateway}，
     * 而本类（支付编排）的救援分支又要调 RefundService 建退款单——两域互有业务往来，
     * 当前 Bean 级尚未成环（RefundService 不依赖 PayService），但一旦退款回调链路
     * 反向引用支付编排就会成环。延迟代理让装配顺序不再敏感，首次真正调用时才解析目标 Bean。
     */
    private final RefundService refundService;

    public PayService(WxPayGateway gateway,
                      OrderMapper orderMapper,
                      OrderLogMapper orderLogMapper,
                      PaymentMapper paymentMapper,
                      UserMapper userMapper,
                      MessageMapper messageMapper,
                      ProductMapper productMapper,
                      StringRedisTemplate redis,
                      TransactionTemplate txTemplate,
                      @Lazy RefundService refundService) {
        this.gateway = gateway;
        this.orderMapper = orderMapper;
        this.orderLogMapper = orderLogMapper;
        this.paymentMapper = paymentMapper;
        this.userMapper = userMapper;
        this.messageMapper = messageMapper;
        this.productMapper = productMapper;
        this.redis = redis;
        this.txTemplate = txTemplate;
        this.refundService = refundService;
    }

    /**
     * 下单事务提交后尝试预支付。**失败不抛异常**，只把原因放进 {@code payParamsError}。
     *
     * <p>为什么不让它抛：订单已经落库、商品已经占住，此时抛异常前端会当作「下单失败」，
     * 用户重点一次就撞 {@code 3004}「该商品已被他人抢先下单」——明明是自己的单。
     */
    public PayVO.PrepayAttempt tryPrepay(Order order) {
        if (!gateway.enabled()) {
            return PayVO.PrepayAttempt.failed("支付功能暂未开通，订单已为你保留");
        }
        LocalDateTime expireAt = order.getPayExpireTime();
        if (expireAt == null || expireAt.isBefore(LocalDateTime.now())) {
            return PayVO.PrepayAttempt.failed("订单已超时");
        }
        User buyer = userMapper.selectById(order.getBuyerId());
        try {
            WxPayGateway.PaySign sign = gateway.prepay(order.getOrderNo(),
                    descriptionOf(order), order.getTotalAmount(),
                    buyer == null ? null : buyer.getOpenid(), expireAt);
            paymentMapper.updatePrepayId(order.getOrderNo(), prepayIdOf(sign));
            return PayVO.PrepayAttempt.ok(PayVO.PayParams.from(sign));
        } catch (BizException e) {
            log.warn("下单后预支付失败 orderNo={} msg={}", order.getOrderNo(), e.getMessage());
            return PayVO.PrepayAttempt.failed(e.getMessage());
        } catch (RuntimeException e) {
            log.error("下单后预支付异常 orderNo={}", order.getOrderNo(), e);
            return PayVO.PrepayAttempt.failed("唤起支付失败，请重试");
        }
    }

    /**
     * O03 发起/重新发起支付。
     *
     * <p>同一订单重复调用会**重新向微信下单**（同一 {@code out_trade_no}，微信只刷新 {@code prepay_id}）。
     * 不做 prepay_id 复用：复用仍要重新签名（{@code timeStamp} 必须新），
     * 而 SDK 只暴露「下单+签名」的合并方法；重新下单的成本是一次 HTTP，
     * 换来的是「不存在拿着过期 prepay_id 去唤起支付」的整类问题。
     */
    public PayVO.PrepayResult prepay(Long uid, String orderNo) {
        Order order = requireOrder(orderNo);
        if (!order.getBuyerId().equals(uid)) {
            // 卖家调用 prepay 是越权且无意义，但不必暴露「这单是不是你的」
            throw new BizException(ErrorCode.ORDER_NOT_PARTICIPANT);
        }
        TradeEnums.Status status = TradeEnums.Status.of(order.getTradeStatus());
        if (status == TradeEnums.Status.CANCELED) {
            throw new BizException(ErrorCode.ORDER_PAY_EXPIRED);
        }
        if (status != TradeEnums.Status.WAIT_PAY) {
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
        }
        if (order.getPayExpireTime() != null && order.getPayExpireTime().isBefore(LocalDateTime.now())) {
            // 惰性关闭：先查微信确认没付过，再关单（顺序反了会把已付款的订单关掉）
            probeAndMaybeClose(order);
            throw new BizException(ErrorCode.ORDER_PAY_EXPIRED);
        }
        Payment payment = paymentMapper.selectByOutTradeNo(orderNo);
        if (payment != null && payment.getStatus() == Payment.STATUS_CLOSED) {
            throw new BizException(ErrorCode.PAY_CLOSED);
        }
        if (!gateway.enabled()) {
            throw new BizException(ErrorCode.PREPAY_FAILED, "支付功能暂未开通");
        }
        User buyer = userMapper.selectById(uid);
        WxPayGateway.PaySign sign = gateway.prepay(orderNo, descriptionOf(order),
                order.getTotalAmount(), buyer == null ? null : buyer.getOpenid(), order.getPayExpireTime());
        paymentMapper.updatePrepayId(orderNo, prepayIdOf(sign));
        return new PayVO.PrepayResult(PayVO.PayParams.from(sign),
                remainSeconds(order.getPayExpireTime()));
    }

    /**
     * O04 支付结果查询（前端主动补偿）。
     *
     * <p>顺序**必须是「先问微信、再考虑关单」**：如果先按本地时间判超时关单再查，
     * 会出现「用户 20:59:58 付款、20:59:59 我们关单、20:59:59 查单发现已支付」这种
     * 钱进了、单没了的结果。哪怕概率只有几秒，这个顺序不能错。
     */
    public PayVO.PayStatusResult payStatus(Long uid, String orderNo) {
        Order order = requireOrder(orderNo);
        boolean participant = order.getBuyerId().equals(uid) || order.getSellerId().equals(uid);
        if (!participant) {
            throw new BizException(ErrorCode.ORDER_NOT_PARTICIPANT);
        }
        if (order.getPayStatus() != null && order.getPayStatus() == TradeEnums.PayStatus.PAID.code()) {
            return new PayVO.PayStatusResult(true,
                    TradeEnums.Status.of(order.getTradeStatus()).name(), order.getPayTime());
        }
        TradeEnums.Status status = TradeEnums.Status.of(order.getTradeStatus());
        if (status.isTerminal() || status == TradeEnums.Status.REFUNDING) {
            return new PayVO.PayStatusResult(false, status.name(), order.getPayTime());
        }

        // 未支付且仍在交易中：问一次微信（可能回调丢了）
        if (gateway.enabled() && allowProbe(orderNo)) {
            try {
                WxPayGateway.PayQuery query = gateway.query(orderNo);
                if (query.isSuccess()) {
                    int expectFen = toFen(order.getTotalAmount());
                    if (query.totalFen() != expectFen) {
                        log.error("查单金额不符（疑似篡改或金额写错） orderNo={} wx={} local={}",
                                orderNo, query.totalFen(), expectFen);
                    } else {
                        LocalDateTime payTime = query.successTime() == null
                                ? LocalDateTime.now() : query.successTime();
                        applyPaid(order, query.transactionId(), payTime, "PROBE");
                        Order fresh = orderMapper.selectById(order.getId());
                        return new PayVO.PayStatusResult(true,
                                TradeEnums.Status.of(fresh.getTradeStatus()).name(), fresh.getPayTime());
                    }
                }
            } catch (BizException e) {
                // 查单失败不影响回答「当前未支付」，前端会按「结果确认中」提示
                log.warn("查单失败（不阻断） orderNo={} msg={}", orderNo, e.getMessage());
            }
        }

        // 仍未支付：若已过支付时限，关闭订单并放回商品
        if (order.getPayExpireTime() != null && order.getPayExpireTime().isBefore(LocalDateTime.now())) {
            boolean closed = closeUnpaid(order, "超时未支付");
            if (closed) {
                return new PayVO.PayStatusResult(false, TradeEnums.Status.CANCELED.name(), null);
            }
        }
        return new PayVO.PayStatusResult(false, status.name(), null);
    }

    // ---------------------------------------------------------------- 回调

    /**
     * PY01 支付回调。
     *
     * @return 处理结论，由 Controller 翻译成微信要求的响应体
     */
    public NotifyOutcome handleNotify(String serial, String nonce, String signature,
                                      String signType, String timestamp, String body) {
        WxPayGateway.PayNotify notify = gateway.parseNotify(serial, nonce, signature, signType, timestamp, body);

        // 商户号/AppID 核对：验签通过只说明报文来自微信私钥，仍要确认它属于本商户
        // （notify_url 配错时，别的商户的回调也会打到这里）。不匹配直接确认收到，避免微信重推
        if (!gateway.matchesMerchant(notify.mchId(), notify.appId())) {
            log.error("支付回调商户号或AppID不匹配，已忽略 outTradeNo={} mchId={} appId={}",
                    notify.outTradeNo(), notify.mchId(), notify.appId());
            return NotifyOutcome.OK;
        }

        Payment payment = paymentMapper.selectByOutTradeNo(notify.outTradeNo());
        if (payment == null) {
            // 报文合法但本地没有这个单号：可能是别的商户串过来的（配错 notify_url），
            // 也可能订单还在上一个事务里没提交完。返回 RETRY 让微信重推，同时必须有人看到这条日志。
            log.error("回调找不到支付单 outTradeNo={} transactionId={}",
                    notify.outTradeNo(), notify.transactionId());
            return NotifyOutcome.RETRY;
        }

        // 先落原文再执行业务：业务失败时至少还有报文可复盘
        LocalDateTime now = LocalDateTime.now();
        paymentMapper.saveRawNotify(notify.outTradeNo(), body, now);

        if (!notify.isSuccess()) {
            // REFUND / CLOSED / PAYERROR 等：不改订单状态，仅留痕（退款走退款回调）
            log.info("回调非成功状态，忽略 outTradeNo={} state={}", notify.outTradeNo(), notify.tradeState());
            return NotifyOutcome.OK;
        }

        int expectFen = toFen(payment.getAmount());
        if (notify.totalFen() != expectFen) {
            // 不回 500：金额永远对不上，重推 8 次也还是对不上，只会放大日志。
            // 这是必须人工介入的事故（要么报文伪造，要么本地金额写错），所以打 ERROR 让告警抓到。
            log.error("回调金额不符 outTradeNo={} wx={}分 local={}分 action=MANUAL_REQUIRED",
                    notify.outTradeNo(), notify.totalFen(), expectFen);
            return NotifyOutcome.AMOUNT_MISMATCH;
        }

        Order order = orderMapper.selectById(payment.getOrderId());
        if (order == null) {
            log.error("回调对应订单不存在 outTradeNo={} orderId={}", notify.outTradeNo(), payment.getOrderId());
            return NotifyOutcome.RETRY;
        }
        LocalDateTime payTime = notify.successTime() == null ? now : notify.successTime();
        applyPaid(order, notify.transactionId(), payTime, "NOTIFY");
        // 无论是否首次生效都回 OK：applyPaid 内部对「无法推进」的场景已打 ERROR，
        // 让微信重推 8 次不会改变结果，只会把日志刷满并延迟下一次真实通知的重试窗口
        return NotifyOutcome.OK;
    }

    /**
     * 推进「已支付」状态。幂等：重复调用只有第一次生效。
     *
     * @return 是否由本次调用完成了状态推进
     */
    public boolean applyPaid(Order order, String transactionId, LocalDateTime payTime, String source) {
        RefundService.PayApplied outcome = txTemplate.execute(status -> {
            int payRows = paymentMapper.casPaySuccess(order.getOrderNo(), transactionId);
            if (payRows == 0) {
                log.info("支付回调重复，已忽略 orderNo={} source={}", order.getOrderNo(), source);
                return RefundService.PayApplied.notApplied();
            }
            Order fresh = orderMapper.selectById(order.getId());
            int orderRows = orderMapper.casPaySuccess(order.getId(), payTime);
            if (orderRows > 0) {
                orderLogMapper.insert(OrderLog.of(order.getId(),
                        TradeEnums.Status.WAIT_PAY, TradeEnums.Status.WAIT_DELIVER,
                        TradeEnums.OperatorType.SYSTEM, null, "支付成功"));
                notifyPaid(fresh);
                log.info("支付成功 orderNo={} transactionId={} source={} amount={}",
                        order.getOrderNo(), transactionId, source, fresh.getTotalAmount());
                return RefundService.PayApplied.plain(fresh);
            }

            // 订单不是「待支付」了：最可能是超时已关闭。钱不能丢，推进到退款中交给退款流程。
            // 救援分支刻意**不释放商品**（不调 productMapper.casReleaseToOnSale）：
            // 收到支付时商品可能已被卖家重新上架卖给他人，强行放回「交易中」会制造二次矛盾，
            // 商品归属维持现状，由退款到账后的人工核实兜底（P2-1 同口径）。
            int rescued = orderMapper.casPaidAfterCancel(order.getId(), payTime);
            if (rescued > 0) {
                orderLogMapper.insert(OrderLog.of(order.getId(),
                        TradeEnums.Status.CANCELED, TradeEnums.Status.REFUNDING,
                        TradeEnums.OperatorType.SYSTEM, null, "订单已关闭后收到支付，转退款处理"));
                notifyPaidAfterCancel(fresh);
                // 同一事务内建退款单（无退款单=资金滞留，见 RefundService#createSystemRefund）
                Refund refund = refundService.createSystemRefund(fresh);
                if (refund == null) {
                    log.error("救援分支未建退款单（订单已有处理中退款，待人工核实） orderNo={} transactionId={} action=MANUAL_REQUIRED",
                            order.getOrderNo(), transactionId);
                }
                log.error("钱已收但订单已关闭，已转退款中 orderNo={} transactionId={}",
                        order.getOrderNo(), transactionId);
                return RefundService.PayApplied.rescue(fresh, refund);
            }

            // 既非待支付也非已取消（已完成/已退款/退款中）：真正的异常，必须人工
            log.error("支付回调无法推进订单状态 orderNo={} tradeStatus={} payStatus={} transactionId={}",
                    order.getOrderNo(), fresh.getTradeStatus(), fresh.getPayStatus(), transactionId);
            return RefundService.PayApplied.notApplied();
        });
        // 微信出账在事务外（HTTP 调用不进事务，失败不回滚已落库状态，见 agree 的三段式纪律）
        if (outcome != null && outcome.applied() && outcome.refund() != null) {
            refundService.dispatchWechatRefund(outcome.refund(), outcome.order());
        }
        return outcome != null && outcome.applied();
    }

    /**
     * 关闭未支付订单（取消/超时共用）。CAS 0→4 成功后才放回商品。
     *
     * <p>微信关单放在事务**外**：它是 HTTP 调用，塞进事务会把数据库行锁的持有时间
     * 从毫秒级拉到秒级，高峰期直接堵死下单。关单失败只告警（见 {@code closeQuietly}）。
     *
     * @return 是否由本次调用关闭
     */
    public boolean closeUnpaid(Order order, String reason) {
        return closeUnpaid(order, reason, TradeEnums.OperatorType.SYSTEM, null);
    }

    /**
     * @param operatorType 谁关的：超时是 SYSTEM，买家主动取消是 BUYER（日志里要能区分，
     *                     否则争议时无法回答「是系统关的还是我自己点的」）
     */
    public boolean closeUnpaid(Order order, String reason,
                               TradeEnums.OperatorType operatorType, Long operatorId) {
        Boolean closed = txTemplate.execute(status -> {
            int rows = orderMapper.casCancel(order.getId(), reason, LocalDateTime.now());
            if (rows == 0) {
                return false;
            }
            productMapper.casReleaseToOnSale(order.getProductId());
            orderLogMapper.insert(OrderLog.of(order.getId(),
                    TradeEnums.Status.WAIT_PAY, TradeEnums.Status.CANCELED,
                    operatorType, operatorId, reason));
            log.info("关闭未支付订单 orderNo={} reason={} operator={}",
                    order.getOrderNo(), reason, operatorType);
            return true;
        });
        if (Boolean.TRUE.equals(closed)) {
            gateway.closeQuietly(order.getOrderNo());
        }
        return Boolean.TRUE.equals(closed);
    }

    // ---------------------------------------------------------------- 内部

    private Order requireOrder(String orderNo) {
        Order order = orderMapper.selectByNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        return order;
    }

    /** 过期前先查微信；查到已支付就补记，避免「关掉一个刚付完款」的订单 */
    private void probeAndMaybeClose(Order order) {
        if (gateway.enabled() && allowProbe(order.getOrderNo())) {
            try {
                WxPayGateway.PayQuery query = gateway.query(order.getOrderNo());
                if (query.isSuccess() && query.totalFen() == toFen(order.getTotalAmount())) {
                    applyPaid(order, query.transactionId(),
                            query.successTime() == null ? LocalDateTime.now() : query.successTime(), "PROBE");
                    return;
                }
            } catch (BizException e) {
                log.warn("关单前查单失败，按未支付处理 orderNo={} msg={}", order.getOrderNo(), e.getMessage());
            }
        }
        closeUnpaid(order, "超时未支付");
    }

    /** 查单节流。Redis 不可用时**放行**：宁可多打几次微信，也不能因为缓存故障让用户查不到支付结果 */
    private boolean allowProbe(String orderNo) {
        try {
            String key = PROBE_KEY + orderNo;
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, Duration.ofMinutes(1));
            }
            return count == null || count <= PROBE_LIMIT_PER_MINUTE;
        } catch (RuntimeException e) {
            log.warn("查单节流不可用，放行 orderNo={}", orderNo);
            return true;
        }
    }

    private void notifyPaid(Order order) {
        try {
            messageMapper.trade(order.getSellerId(), "有新订单",
                    "买家已付款 ¥" + MoneyUtil.toPlain(order.getTotalAmount()) + "，请尽快交付",
                    "ORDER", order.getId());
            messageMapper.trade(order.getBuyerId(), "支付成功",
                    "「" + order.getProductTitle() + "」已付款，等待卖家交付", "ORDER", order.getId());
        } catch (RuntimeException e) {
            // 消息只是触达手段，钱已经付了、状态已经推进，不能因写消息失败回滚支付
            log.warn("支付成功消息写入失败（忽略） orderNo={}", order.getOrderNo(), e);
        }
    }

    private void notifyPaidAfterCancel(Order order) {
        try {
            messageMapper.trade(order.getBuyerId(), "支付成功（订单已关闭）",
                    "已收到你的付款，但该订单已关闭，我们将尽快为你原路退款", "ORDER", order.getId());
        } catch (RuntimeException e) {
            log.warn("异常支付消息写入失败（忽略） orderNo={}", order.getOrderNo(), e);
        }
    }

    private static String descriptionOf(Order order) {
        String title = order.getProductTitle() == null ? "" : order.getProductTitle();
        return "校园集市-" + title;
    }

    /** {@code package} 字段形如 {@code prepay_id=wx25...}，取出纯 id 落库便于排查 */
    private static String prepayIdOf(WxPayGateway.PaySign sign) {
        String pkg = sign.packageVal();
        if (pkg == null) {
            return null;
        }
        int at = pkg.indexOf('=');
        return at < 0 ? pkg : pkg.substring(at + 1);
    }

    private static int remainSeconds(LocalDateTime deadline) {
        if (deadline == null) {
            return 0;
        }
        long sec = java.time.Duration.between(LocalDateTime.now(), deadline).getSeconds();
        return (int) Math.max(0, sec);
    }

    /** 元 → 分；异常值返回 -1，让调用方的「金额不符」分支去告警，而不是抛异常打断回调 */
    private static int toFen(BigDecimal yuan) {
        try {
            return MoneyUtil.toFen(yuan);
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    /** 回调处理结论。Controller 据此决定回 200 还是 500 */
    public enum NotifyOutcome {
        /** 正常处理（含「已处理过」的重复回调） */
        OK,
        /** 金额不符：报文留痕、状态不动，但**不回 500**（重推无意义） */
        AMOUNT_MISMATCH,
        /** 需要微信重推（数据还没就绪、本地异常） */
        RETRY
    }
}
