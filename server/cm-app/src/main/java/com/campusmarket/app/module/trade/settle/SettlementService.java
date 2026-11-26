package com.campusmarket.app.module.trade.settle;

import com.campusmarket.app.module.message.MessageMapper;
import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.module.system.user.User;
import com.campusmarket.app.module.system.user.UserMapper;
import com.campusmarket.app.module.trade.order.Order;
import com.campusmarket.app.module.trade.order.OrderMapper;
import com.campusmarket.app.module.trade.order.TradeEnums;
import com.campusmarket.app.module.trade.auth.TransferAuthService;
import com.campusmarket.app.module.trade.auth.UserWallet;
import com.campusmarket.app.module.trade.pay.WxPayGateway;
import com.campusmarket.app.web.cursor.CursorCodec;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.campusmarket.common.money.MoneyUtil;
import com.campusmarket.common.util.BizNoGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 结算：建单、转账、重试、主动同步、回调。
 *
 * <h3>为什么结算独立于订单</h3>
 * 订单在「确认收货」那一刻就终态了，而钱可能还没到：卖家要在微信里确认收款、
 * 确认页可能不点、24 小时不点微信会自动关单、平台余额可能不足、卖家可能没实名。
 * 这些都是**订单已完成之后**的事。把它们塞进订单状态，就会出现
 * 「订单到底算不算完成」这种没有答案的问题。
 *
 * <h3>三条资金纪律</h3>
 * <ol>
 *   <li><b>转账失败不回滚完成状态</b>：钱晚到是运营问题，不是交易问题。
 *       回滚会让买家看到「确认收货失败」，然后他多半会再点一次——那才是真的乱。</li>
 *   <li><b>同一笔钱只用一个 {@code out_bill_no}</b>：重试复用原单号（微信幂等），
 *       只有「微信把单子关了」才换号重发，因为那时原单号已是终态。</li>
 *   <li><b>到账只认微信说的</b>：我们不因为「调用返回 200」就标记到账，
 *       必须 state=SUCCESS（回调或查单）。</li>
 * </ol>
 */
@Service
public class SettlementService {

    private static final Logger log = LoggerFactory.getLogger(SettlementService.class);

    /** 微信商家转账单笔下限 0.10 元 */
    private static final BigDecimal MIN_TRANSFER = new BigDecimal("0.10");

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 30;

    /** 转账备注（微信上限 32 字符，用户收款时可见） */
    private static final String TRANSFER_REMARK = "校园集市-闲置出售货款";

    private static final DateTimeFormatter CURSOR_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SettlementMapper settlementMapper;
    private final OrderMapper orderMapper;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final WxPayGateway gateway;
    private final TransferAuthService transferAuthService;
    private final ConfigService configService;
    private final CursorCodec cursorCodec;

    public SettlementService(SettlementMapper settlementMapper,
                             OrderMapper orderMapper,
                             UserMapper userMapper,
                             MessageMapper messageMapper,
                             WxPayGateway gateway,
                             TransferAuthService transferAuthService,
                             ConfigService configService,
                             CursorCodec cursorCodec) {
        this.settlementMapper = settlementMapper;
        this.orderMapper = orderMapper;
        this.userMapper = userMapper;
        this.messageMapper = messageMapper;
        this.gateway = gateway;
        this.transferAuthService = transferAuthService;
        this.configService = configService;
        this.cursorCodec = cursorCodec;
    }

    // ---------------------------------------------------------------- 建单

    /**
     * 确认收货时建结算单。**必须在调用方的事务里执行**（与订单 FINISHED 同一个事务），
     * 否则会出现「订单完成了但没有结算单」——这种单子没人会去看，等于卖家白送。
     *
     * <p>幂等靠 {@code uk_order}：重复确认（弱网重试、自动确认与手动确认撞车）会撞 1062，
     * 此时把已存在的那笔读出来返回，不当异常。
     *
     * @return 结算单（已存在时是已有的那笔）
     */
    public Settlement createOnFinish(Order order) {
        Settlement settlement = new Settlement();
        settlement.setOrderId(order.getId());
        settlement.setSellerId(order.getSellerId());
        settlement.setTotalAmount(order.getTotalAmount());
        settlement.setPlatformFee(order.getPlatformFee());
        settlement.setAmount(order.getSettleAmount());
        settlement.setStatus(TradeEnums.SettleStatus.WAIT_TRANSFER.code());
        settlement.setOutBillNo(BizNoGenerator.settleNo());
        try {
            settlementMapper.insert(settlement);
            return settlement;
        } catch (DuplicateKeyException e) {
            Settlement existing = settlementMapper.selectByOrderId(order.getId());
            if (existing == null) {
                // 撞了唯一键却查不到，只能是并发事务还没提交，交给上层重试
                throw e;
            }
            log.info("结算单已存在，复用 orderNo={} billNo={}", order.getOrderNo(), existing.getOutBillNo());
            return existing;
        }
    }

    // ---------------------------------------------------------------- 转账

    /**
     * 发起/续做一笔转账。**幂等且可反复调用**（确认收货、重试任务、主动同步都会调它）。
     *
     * <p>顺序刻意是「先 CAS 落库、再调微信」：库里先留下「我正在转账」的痕迹，
     * 万一进程在 HTTP 中途被杀，重启后能看到这张单卡在「转账中」，
     * 用查询接口问微信真实状态，而不是靠猜。
     *
     * @return 转账后的最新结算单（永不返回 null，除非传入 null）
     */
    public Settlement transfer(Settlement settlement) {
        if (settlement == null) {
            return null;
        }
        TradeEnums.SettleStatus status = TradeEnums.SettleStatus.of(settlement.getStatus());
        // 终态（已到账/转人工/已过期）与「等用户确认」都不该重新发起：
        // 后者重新发起会刷新微信侧的 package，用户手里那个旧 package 立刻失效
        if (status.isTerminal() || status == TradeEnums.SettleStatus.WAIT_CONFIRM) {
            return settlement;
        }
        if (settlement.getAmount() == null || settlement.getAmount().compareTo(MIN_TRANSFER) < 0) {
            // 应结 0.05 元这种单子微信转不出去，只能人工（转账下限就是 0.10）
            return markManual(settlement, "应结金额 ¥"
                    + (settlement.getAmount() == null ? "0" : settlement.getAmount().toPlainString())
                    + " 低于转账下限 ¥0.10，需人工处理");
        }
        if (!gateway.transferEnabled()) {
            return markManual(settlement, "商家转账未开通或未配置转账场景，需人工处理");
        }
        User seller = userMapper.selectById(settlement.getSellerId());
        if (seller == null || seller.getOpenid() == null || seller.getOpenid().isBlank()) {
            return markManual(settlement, "卖家缺少微信标识，无法转账，需引导重新进入小程序");
        }

        LocalDateTime now = LocalDateTime.now();
        // 已授权 → 免确认转账；未授权 → 保留原「需收款人确认」模式兜底
        UserWallet wallet = transferAuthService.authorizedWallet(settlement.getSellerId());
        String transferMode = wallet == null ? "CONFIRM" : "AUTH";
        String authorizationId = wallet == null ? null : wallet.getAuthorizationId();
        if (settlementMapper.casStartTransfer(settlement.getId(), now, transferMode, authorizationId) == 0) {
            // 别的线程/实例已经接管（或已经到账），读最新状态返回即可
            Settlement fresh = settlementMapper.selectById(settlement.getId());
            return fresh == null ? settlement : fresh;
        }
        try {
            WxPayGateway.TransferBill bill = wallet == null
                    ? gateway.createTransfer(settlement.getOutBillNo(), seller.getOpenid(),
                            settlement.getAmount(), TRANSFER_REMARK)
                    : gateway.createTransferBillWithAuth(settlement.getOutBillNo(), authorizationId,
                            settlement.getAmount(), TRANSFER_REMARK);
            applyBill(settlement, bill);
            if (wallet != null) {
                // 免确认转账成功发起，记录最近一次转账单号供排查（失败不影响主流程）
                transferAuthService.recordTransfer(settlement.getSellerId(), settlement.getOutBillNo());
            }
        } catch (BizException e) {
            if (wallet != null && isAuthFailure(e)) {
                // 授权失效：撤销本地授权，并用**同一个 out_bill_no** 回落需确认模式（微信幂等）
                log.warn("免确认转账被拒，回落需确认模式 billNo={} code={}",
                        settlement.getOutBillNo(), payloadOf(e));
                transferAuthService.revoke(settlement.getSellerId(), "免确认转账失败：" + payloadOf(e));
                settlementMapper.updateTransferMode(settlement.getId(), "CONFIRM", null);
                try {
                    applyBill(settlement, gateway.createTransfer(settlement.getOutBillNo(),
                            seller.getOpenid(), settlement.getAmount(), TRANSFER_REMARK));
                } catch (BizException fallback) {
                    handleTransferFailure(settlement, fallback);
                }
            } else {
                handleTransferFailure(settlement, e);
            }
        } catch (RuntimeException e) {
            log.error("发起转账异常 billNo={}", settlement.getOutBillNo(), e);
            scheduleRetryOrManual(settlement, "转账异常：" + e.getClass().getSimpleName());
        }
        Settlement fresh = settlementMapper.selectById(settlement.getId());
        return fresh == null ? settlement : fresh;
    }

    /** 把微信返回的单据状态映射到我们的状态机（唯一映射入口，查单与回调共用） */
    private void applyBill(Settlement settlement, WxPayGateway.TransferBill bill) {
        applyState(settlement, bill.state(), bill.transferBillNo(), bill.packageInfo(), bill.failReason());
    }

    private void applyState(Settlement settlement, WxPayGateway.TransferState state,
                            String transferBillNo, String packageInfo, String failReason) {
        switch (state) {
            case SUCCESS -> markArrived(settlement, transferBillNo);
            case WAIT_USER_CONFIRM -> {
                settlementMapper.updateTransferResult(settlement.getId(),
                        TradeEnums.SettleStatus.WAIT_CONFIRM.code(), transferBillNo, packageInfo, "");
                log.info("转账待收款人确认 billNo={} transferBillNo={}", settlement.getOutBillNo(), transferBillNo);
            }
            case ACCEPTED, PROCESSING, TRANSFERING, CANCELING -> {
                // 非终态：微信还在处理，等回调；回调丢了由定时任务兜底查单
                settlementMapper.updateTransferResult(settlement.getId(),
                        TradeEnums.SettleStatus.TRANSFERING.code(), transferBillNo, packageInfo, "");
                log.info("转账处理中 billNo={} state={}", settlement.getOutBillNo(), state);
            }
            case FAIL, CANCELLED -> scheduleRetryOrManual(settlement,
                    "微信转账失败：" + (failReason == null || failReason.isBlank() ? state.name() : failReason));
            default -> scheduleRetryOrManual(settlement, "微信返回未知转账状态：" + state);
        }
    }

    /**
     * 到账。CAS 影响 0 行说明别处已经处理过，直接返回——<b>通知也只能发一次</b>，
     * 否则卖家会收到两条「收入到账」。
     */
    private void markArrived(Settlement settlement, String transferBillNo) {
        LocalDateTime now = LocalDateTime.now();
        if (settlementMapper.casArrived(settlement.getId(), now, transferBillNo) == 0) {
            log.info("结算已到账（重复通知） billNo={}", settlement.getOutBillNo());
            return;
        }
        log.info("结算到账 billNo={} seller={} amount={} transferBillNo={}",
                settlement.getOutBillNo(), settlement.getSellerId(),
                MoneyUtil.toPlain(settlement.getAmount()), transferBillNo);
        notifyQuietly(settlement.getSellerId(), "收入已到账",
                "¥" + MoneyUtil.toPlain(settlement.getAmount()) + " 已转入你的微信零钱，请查收", settlement);
    }

    private Settlement markManual(Settlement settlement, String reason) {
        settlementMapper.casManual(settlement.getId(), truncate(reason, 300));
        log.warn("结算转人工 billNo={} reason={}", settlement.getOutBillNo(), reason);
        notifyQuietly(settlement.getSellerId(), "货款结算处理中",
                "¥" + MoneyUtil.toPlain(settlement.getAmount()) + " 的结算需要人工处理，我们会在 24 小时内跟进", settlement);
        Settlement fresh = settlementMapper.selectById(settlement.getId());
        return fresh == null ? settlement : fresh;
    }

    /**
     * 失败分流：能重试的排重试，不能重试的直接转人工。
     *
     * <p>微信错误码里只有少数是「等会儿再来」能解决的（系统异常、频率超限、余额不足），
     * 其余（参数错、用户未实名、单号已终态、产品未开通）重试一百次也一样，
     * 继续重试只会让失败日志淹没真正的问题。
     */
    private void handleTransferFailure(Settlement settlement, BizException e) {
        String code = e.getPayload() instanceof String s ? s : "";
        String message = code + (code.isEmpty() ? "" : " ") + e.getMessage();
        switch (code) {
            case "ALREADY_EXISTS", "ORDER_CLOSED" -> {
                // 单号已是终态：不能换号重发（会重复出钱），只能问微信这张单到底怎么样了
                log.warn("转账单已存在或已关闭，转查单 billNo={} code={}", settlement.getOutBillNo(), code);
                try {
                    applyBill(settlement, gateway.queryTransfer(settlement.getOutBillNo()));
                } catch (RuntimeException queryError) {
                    log.error("查单也失败 billNo={}", settlement.getOutBillNo(), queryError);
                    scheduleRetryOrManual(settlement, "查单失败：" + code);
                }
            }
            case "USER_ERROR", "NOT_ENABLED", "PARAM_ERROR", "NO_OPENID" -> markManual(settlement, message);
            default -> scheduleRetryOrManual(settlement, message);
        }
    }

    /**
     * 微信拒绝免确认转账时的错误码特征：授权不存在 / 已失效 / 缺授权 ID。
     *
     * <p>只有这类错误才值得回落「需收款人确认」模式——余额不足、参数错等错误
     * 换模式也一样失败，回落反而多打一次微信接口。
     */
    private static boolean isAuthFailure(BizException e) {
        String code = payloadOf(e);
        return "NO_AUTHORIZATION".equals(code) || code.contains("AUTHORIZATION");
    }

    /** 安全取 {@link BizException#getPayload()}（本项目约定为微信错误码字符串） */
    private static String payloadOf(BizException e) {
        return e.getPayload() instanceof String code ? code : "";
    }

    /**
     * 排重试或转人工。
     *
     * <p>间隔读 {@code mk.settle.retry.intervals}（默认 10min / 1h / 6h），按已重试次数取第 n 个；
     * 次数超过 {@code mk.settle.max.retry} 就转人工——**无限重试等于假装在处理**。
     */
    private void scheduleRetryOrManual(Settlement settlement, String reason) {
        int max = Math.max(1, configService.getInt("mk.settle.max.retry", 3));
        int retried = (settlement.getRetryCount() == null ? 0 : settlement.getRetryCount()) + 1;
        if (retried > max) {
            markManual(settlement, "已重试 " + max + " 次仍失败：" + reason);
            return;
        }
        long delaySeconds = retryIntervalSeconds(retried);
        LocalDateTime next = LocalDateTime.now().plusSeconds(delaySeconds);
        settlementMapper.scheduleRetry(settlement.getId(), retried, next, truncate(reason, 300));
        log.warn("结算转账失败，{} 秒后重试（第 {} 次） billNo={} reason={}",
                delaySeconds, retried, settlement.getOutBillNo(), reason);
    }

    private long retryIntervalSeconds(int attempt) {
        String raw = configService.getString("mk.settle.retry.intervals", "600,3600,21600");
        long[] intervals;
        try {
            String[] parts = raw.split(",");
            intervals = new long[parts.length];
            for (int i = 0; i < parts.length; i++) {
                intervals[i] = Math.max(60L, Long.parseLong(parts[i].trim()));
            }
        } catch (NumberFormatException e) {
            log.warn("参数 mk.settle.retry.intervals 格式不对（'{}'），回落 600,3600,21600", raw);
            intervals = new long[]{600L, 3600L, 21600L};
        }
        if (intervals.length == 0) {
            return 600L;
        }
        return intervals[Math.min(attempt - 1, intervals.length - 1)];
    }

    // ---------------------------------------------------------------- ST03 主动同步

    /**
     * 用户从微信收款确认页回来后调用。
     *
     * <p>为什么不能只等回调：回调会丢、会延迟（官方建议「必须接入查询兜底」）。
     * 用户刚点完确认收款就回来看「到账没」，此时最该给的就是一次实时查询。
     */
    public SettlementVO.Sync sync(Long uid, String billNo) {
        Settlement settlement = settlementMapper.selectByOutBillNo(billNo);
        if (settlement == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "结算单不存在");
        }
        if (!settlement.getSellerId().equals(uid)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        TradeEnums.SettleStatus status = TradeEnums.SettleStatus.of(settlement.getStatus());
        if (status == TradeEnums.SettleStatus.WAIT_TRANSFER || status == TradeEnums.SettleStatus.RETRYING) {
            // 从来没发出去过（比如确认收货时转账服务抖动）：这里补发
            settlement = transfer(settlement);
            status = TradeEnums.SettleStatus.of(settlement.getStatus());
        } else if (!status.isTerminal() && gateway.transferEnabled()) {
            try {
                applyBill(settlement, gateway.queryTransfer(billNo));
            } catch (RuntimeException e) {
                // 查单失败不该让用户看到报错：他刚点完「确认收款」，页面提示「处理中」比报错好
                log.warn("主动查单失败 billNo={}", billNo, e);
            }
            Settlement fresh = settlementMapper.selectById(settlement.getId());
            if (fresh != null) {
                settlement = fresh;
                status = TradeEnums.SettleStatus.of(settlement.getStatus());
            }
        }
        if (status != TradeEnums.SettleStatus.ARRIVED) {
            throw new BizException(ErrorCode.SETTLE_NOT_ARRIVED);
        }
        return new SettlementVO.Sync(status.apiName(), settlement.getArriveTime(),
                settlement.getRetryCount() == null ? 0 : settlement.getRetryCount());
    }

    // ---------------------------------------------------------------- ST04 回调

    /**
     * 商家转账回调（{@code MCHTRANSFER.BILL.FINISHED}）。
     *
     * @return 是否需要微信重推（本地暂时找不到这张单）
     */
    public boolean handleNotify(String serial, String nonce, String signature,
                                String signType, String timestamp, String body) {
        WxPayGateway.TransferNotify notify =
                gateway.parseTransferNotify(serial, nonce, signature, signType, timestamp, body);
        Settlement settlement = settlementMapper.selectByOutBillNo(notify.outBillNo());
        if (settlement == null) {
            log.error("转账回调找不到结算单 outBillNo={} transferBillNo={} state={}",
                    notify.outBillNo(), notify.transferBillNo(), notify.state());
            return true;
        }
        // 金额核对：微信说的分 vs 本地金额 × 100。不一致属于资金事故，必须人工介入
        int expectFen = toFen(settlement.getAmount());
        if (notify.amountFen() > 0 && expectFen > 0 && notify.amountFen() != expectFen) {
            log.error("转账回调金额不符 outBillNo={} wx={}分 local={}分 action=MANUAL_REQUIRED",
                    notify.outBillNo(), notify.amountFen(), expectFen);
            markManual(settlement, "回调金额与本地不一致：微信 " + notify.amountFen() + " 分，本地 " + expectFen + " 分");
            return false;
        }
        applyState(settlement, notify.stateEnum(), notify.transferBillNo(), null, notify.failReason());
        return false;
    }

    // ---------------------------------------------------------------- ST01 / ST02

    public SettlementVO.Page list(Long uid, String statusParam, String cursor, Integer limit) {
        Integer status = parseStatus(statusParam);
        int size = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);

        LocalDateTime cursorTime = null;
        Long cursorId = null;
        boolean cursorPinned = false;
        if (cursor != null && !cursor.isBlank()) {
            Map<String, String> payload = cursorCodec.decode(cursor);
            cursorTime = parseCursorTime(payload.get("t"));
            cursorId = parseCursorId(payload.get("i"));
            cursorPinned = "1".equals(payload.get("p"));
        }

        List<SettlementCardRow> rows = settlementMapper.selectPage(uid, status,
                cursorTime, cursorId, cursorPinned, size + 1);
        boolean hasMore = rows.size() > size;
        List<SettlementCardRow> page = hasMore ? rows.subList(0, size) : rows;

        List<SettlementVO.Card> items = new ArrayList<>(page.size());
        for (SettlementCardRow row : page) {
            TradeEnums.SettleStatus st = TradeEnums.SettleStatus.of(row.getStatus());
            items.add(new SettlementVO.Card(
                    row.getOutBillNo(),
                    row.getOrderNo(),
                    row.getProductTitle(),
                    row.getTotalAmount(),
                    row.getPlatformFee(),
                    row.getAmount(),
                    st.apiName(),
                    st.label(),
                    st == TradeEnums.SettleStatus.WAIT_CONFIRM ? row.getPackageInfo() : null,
                    st == TradeEnums.SettleStatus.WAIT_CONFIRM ? expireAtOf(row.getRequestTime()) : null,
                    row.getCreateTime()));
        }
        String nextCursor = hasMore && !page.isEmpty() ? encodeCursor(page.get(page.size() - 1)) : null;
        return new SettlementVO.Page(items, nextCursor, hasMore);
    }

    public SettlementVO.Summary summary(Long uid) {
        SettlementSummaryRow row = settlementMapper.selectSummary(uid);
        User seller = userMapper.selectById(uid);
        boolean needSetup = seller == null || seller.getOpenid() == null || seller.getOpenid().isBlank();
        BigDecimal arrived = row == null || row.getArrivedAmount() == null ? BigDecimal.ZERO : row.getArrivedAmount();
        BigDecimal pending = row == null || row.getPendingAmount() == null ? BigDecimal.ZERO : row.getPendingAmount();
        int waitConfirm = row == null || row.getWaitConfirmCount() == null ? 0 : row.getWaitConfirmCount();
        if (row != null && row.getAbnormalCount() != null && row.getAbnormalCount() > 0) {
            // 不进接口（契约只有 4 个字段），但要能被日志/告警看到
            log.warn("卖家 {} 有 {} 笔结算处于人工/过期状态", uid, row.getAbnormalCount());
        }
        return new SettlementVO.Summary(arrived, pending, waitConfirm, needSetup);
    }

    // ---------------------------------------------------------------- 定时任务入口

    /**
     * 结算兜底扫描，供定时任务调用。做三件事：
     * <ol>
     *   <li>到点重试的失败单（{@code status=4}）；</li>
     *   <li>卡在「转账中」太久的单（{@code status=1}）→ 查单推进；</li>
     *   <li>「待确认收款」超过有效期（默认 24h）的单 → 查单；微信已关单的换号重发。</li>
     * </ol>
     *
     * <p>第 3 条是这套设计里最关键的一条：微信 24h 未确认收款会自动关单并把钱退回商户，
     * 如果我们不做换号重发，卖家点一次「忽略」，这笔钱就永远停在「待确认」——
     * 表面上没人亏，实际上卖家白送了东西。
     */
    public int retryBatch(int limit) {
        int handled = 0;
        LocalDateTime now = LocalDateTime.now();

        for (Settlement settlement : settlementMapper.selectRetryDue(now, limit)) {
            handled += safeTransfer(settlement);
        }

        int expireHours = Math.max(1, configService.getInt("mk.settle.bill.expire.hours", 24));
        LocalDateTime staleBefore = now.minusHours(expireHours);
        for (Settlement settlement : settlementMapper.selectStale(staleBefore, limit)) {
            handled += safeReconcile(settlement, staleBefore);
        }
        return handled;
    }

    private int safeTransfer(Settlement settlement) {
        try {
            transfer(settlement);
            return 1;
        } catch (RuntimeException e) {
            // 单笔失败不能中断整批：一笔坏数据不该让后面所有结算永远扫不到
            log.error("结算重试失败 billNo={}", settlement.getOutBillNo(), e);
            return 0;
        }
    }

    /**
     * 处理「长时间没变化」的单：问微信真实状态，必要时换号重发。
     */
    private int safeReconcile(Settlement settlement, LocalDateTime staleBefore) {
        try {
            if (!gateway.transferEnabled()) {
                return 0;
            }
            WxPayGateway.TransferBill bill = gateway.queryTransfer(settlement.getOutBillNo());
            WxPayGateway.TransferState state = bill.state();
            if (state == WxPayGateway.TransferState.CANCELLED || state == WxPayGateway.TransferState.FAIL) {
                // 钱已退回商户：换新单号重发，否则这笔结算永远转不出去
                String reason = state == WxPayGateway.TransferState.CANCELLED
                        ? "超过 " + expireHoursOfBill() + " 小时未确认收款，微信已关单，重新发起"
                        : "微信转账失败：" + (bill.failReason() == null ? state.name() : bill.failReason());
                String newBillNo = BizNoGenerator.settleNo();
                if (settlementMapper.casReissue(settlement.getId(), newBillNo, reason) > 0) {
                    log.warn("结算换号重发 old={} new={} reason={}",
                            settlement.getOutBillNo(), newBillNo, reason);
                    Settlement fresh = settlementMapper.selectById(settlement.getId());
                    if (fresh != null) {
                        transfer(fresh);
                    }
                }
                return 1;
            }
            if (state == WxPayGateway.TransferState.WAIT_USER_CONFIRM
                    && settlement.getRequestTime() != null
                    && settlement.getRequestTime().isBefore(staleBefore)) {
                // 微信侧还挂着但已过我们记录的 24h：不主动撤销（让卖家还有机会点），只留痕
                log.info("结算待确认已超时，微信侧仍在等用户确认 billNo={} requestTime={}",
                        settlement.getOutBillNo(), settlement.getRequestTime());
                return 0;
            }
            applyBill(settlement, bill);
            return 1;
        } catch (RuntimeException e) {
            log.error("结算对账失败 billNo={}", settlement.getOutBillNo(), e);
            return 0;
        }
    }

    private int expireHoursOfBill() {
        return Math.max(1, configService.getInt("mk.settle.bill.expire.hours", 24));
    }

    // ---------------------------------------------------------------- 内部

    private LocalDateTime expireAtOf(LocalDateTime requestTime) {
        return requestTime == null ? null : requestTime.plusHours(expireHoursOfBill());
    }

    private String encodeCursor(SettlementCardRow last) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("p", last.getStatus() != null && last.getStatus() == TradeEnums.SettleStatus.WAIT_CONFIRM.code()
                ? "1" : "0");
        payload.put("t", last.getCreateTime() == null ? "" : last.getCreateTime().format(CURSOR_TIME));
        payload.put("i", last.getCursorId() == null ? "0" : String.valueOf(last.getCursorId()));
        return cursorCodec.encode(payload);
    }

    private static LocalDateTime parseCursorTime(String value) {
        if (value == null || value.isBlank()) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
        try {
            return LocalDateTime.parse(value, CURSOR_TIME);
        } catch (RuntimeException e) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
    }

    private static Long parseCursorId(String value) {
        try {
            return value == null ? 0L : Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
    }

    /** 非法状态值不静默忽略：静默会让用户以为「筛选没生效」 */
    private static Integer parseStatus(String param) {
        if (param == null || param.isBlank()) {
            return null;
        }
        String name = param.trim().toUpperCase(Locale.ROOT);
        for (TradeEnums.SettleStatus status : TradeEnums.SettleStatus.values()) {
            if (status.apiName().equals(name)) {
                return status.code();
            }
        }
        throw BizException.paramInvalid("status 取值不合法");
    }

    private void notifyQuietly(Long userId, String title, String content, Settlement settlement) {
        try {
            messageMapper.trade(userId, title, content, "SETTLE", settlement.getOrderId());
        } catch (RuntimeException e) {
            log.warn("结算消息写入失败（忽略） billNo={}", settlement.getOutBillNo(), e);
        }
    }

    private static int toFen(BigDecimal yuan) {
        try {
            return MoneyUtil.toFen(yuan);
        } catch (ArithmeticException e) {
            return -1;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
