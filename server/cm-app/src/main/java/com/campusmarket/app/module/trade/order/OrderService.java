package com.campusmarket.app.module.trade.order;

import com.campusmarket.app.module.market.product.Product;
import com.campusmarket.app.module.market.product.ProductEnums;
import com.campusmarket.app.module.market.product.ProductMapper;
import com.campusmarket.app.module.message.MessageMapper;
import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.module.system.user.User;
import com.campusmarket.app.module.system.user.UserMapper;
import com.campusmarket.app.module.trade.pay.PayService;
import com.campusmarket.app.module.trade.pay.PayVO;
import com.campusmarket.app.module.trade.pay.Payment;
import com.campusmarket.app.module.trade.pay.PaymentMapper;
import com.campusmarket.app.module.trade.refund.Refund;
import com.campusmarket.app.module.trade.refund.RefundMapper;
import com.campusmarket.app.module.trade.settle.Settlement;
import com.campusmarket.app.module.trade.settle.SettlementMapper;
import com.campusmarket.app.module.trade.settle.SettlementService;
import com.campusmarket.app.support.crypto.ContactCipher;
import com.campusmarket.app.web.cursor.CursorCodec;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.campusmarket.common.money.FeeQuote;
import com.campusmarket.common.money.MoneyUtil;
import com.campusmarket.common.money.PlatformFeeCalculator;
import com.campusmarket.common.util.BizNoGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 订单业务：确认页、下单、列表、详情、取消、日志。
 *
 * <h3>下单为什么用 TransactionTemplate 而不是 {@code @Transactional}</h3>
 * 因为要**捕获并分辨** 1062 唯一键冲突（{@code uk_product_active}），而捕获位置必须在事务边界之外：
 * 在 {@code @Transactional} 方法内部 catch 住异常，事务已被标记 rollback-only，
 * 后续再查「是不是我自己重复下单」会拿到一个只能回滚的会话。
 * 显式事务块把「写」的范围画清楚：块内的异常一律回滚，块外再做幂等查询。
 *
 * <h3>金额口径（改这里前先看 PRD D3）</h3>
 * 买家实付 = 标价；服务费向**卖家**收；卖家实收 = 标价 − 服务费。
 * 因此下单时 {@code total_amount = price}、{@code settle_amount = price - fee}，
 * 三者一致由库表 CHECK 约束兜底（{@code chk_order_amount}）。
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 30;
    private static final DateTimeFormatter CURSOR_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 应结金额低于这个数，微信商家转账会失败（单笔最低 0.1 元） */
    private static final BigDecimal MIN_SETTLE = new BigDecimal("0.10");

    private final OrderMapper orderMapper;
    private final OrderLogMapper orderLogMapper;
    private final ProductMapper productMapper;
    private final PaymentMapper paymentMapper;
    private final UserMapper userMapper;
    private final PayService payService;
    private final ContactCipher contactCipher;
    private final ConfigService configService;
    private final CursorCodec cursorCodec;
    private final TransactionTemplate txTemplate;
    private final SettlementService settlementService;
    private final SettlementMapper settlementMapper;
    private final ContactViewLogMapper contactViewLogMapper;
    private final MessageMapper messageMapper;
    private final RefundMapper refundMapper;

    public OrderService(OrderMapper orderMapper,
                        OrderLogMapper orderLogMapper,
                        ProductMapper productMapper,
                        PaymentMapper paymentMapper,
                        UserMapper userMapper,
                        PayService payService,
                        ContactCipher contactCipher,
                        ConfigService configService,
                        CursorCodec cursorCodec,
                        TransactionTemplate txTemplate,
                        SettlementService settlementService,
                        SettlementMapper settlementMapper,
                        ContactViewLogMapper contactViewLogMapper,
                        MessageMapper messageMapper,
                        RefundMapper refundMapper) {
        this.orderMapper = orderMapper;
        this.orderLogMapper = orderLogMapper;
        this.productMapper = productMapper;
        this.paymentMapper = paymentMapper;
        this.userMapper = userMapper;
        this.payService = payService;
        this.contactCipher = contactCipher;
        this.configService = configService;
        this.cursorCodec = cursorCodec;
        this.txTemplate = txTemplate;
        this.settlementService = settlementService;
        this.settlementMapper = settlementMapper;
        this.contactViewLogMapper = contactViewLogMapper;
        this.messageMapper = messageMapper;
        this.refundMapper = refundMapper;
    }

    // ---------------------------------------------------------------- O01 确认订单页

    /**
     * 确认订单页信息。
     *
     * <p><b>确认页故意不显示服务费明细</b>（契约 §4.5 O01）：减免下单前的犹豫点。
     * 服务费向卖家收，买家实付恒等于标价，所以这里只给一个 {@code totalAmount} 是准确的，不是隐瞒。
     */
    public OrderVO.ConfirmInfo confirmInfo(Long uid, Integer tokenSchoolId, String productIdRaw) {
        int schoolId = requireSchoolId(tokenSchoolId);
        Long productId = parseId(productIdRaw, "商品");
        Product product = productMapper.selectHeader(productId);
        if (product == null || ProductEnums.Status.of(product.getStatus()) == ProductEnums.Status.DELETED) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        if (product.getSellerId().equals(uid)) {
            throw new BizException(ErrorCode.PRODUCT_OWN);
        }
        if (!product.getSchoolId().equals(schoolId)) {
            throw new BizException(ErrorCode.SCHOOL_MISMATCH);
        }
        if (ProductEnums.Status.of(product.getStatus()) != ProductEnums.Status.ON_SALE) {
            throw new BizException(ErrorCode.PRODUCT_NOT_ON_SALE);
        }

        User buyer = userMapper.selectById(uid);
        Order lastContact = orderMapper.selectLastContact(uid);
        String name = lastContact == null ? "" : nullToEmpty(lastContact.getContactName());
        String phone = buyer == null || buyer.getPhoneCipher() == null
                ? null : contactCipher.decrypt(buyer.getPhoneCipher());

        ProductEnums.Cond cond = ProductEnums.Cond.of(product.getCondLevel());
        ProductEnums.Delivery delivery = ProductEnums.Delivery.of(product.getDeliveryType());
        return new OrderVO.ConfirmInfo(
                new OrderVO.ProductBrief(String.valueOf(product.getId()), product.getTitle(),
                        product.getCoverUrl(), cond.name(), cond.label(), product.getPrice()),
                new OrderVO.DefaultContact(name, phone),
                delivery.name(),
                nullToEmpty(product.getMeetPlace()),
                payTimeoutMinutes(),
                product.getPrice());
    }

    // ---------------------------------------------------------------- O02 创建订单

    public OrderVO.CreateResult create(Long uid, Integer tokenSchoolId, OrderRequest.Create request) {
        int schoolId = requireSchoolId(tokenSchoolId);
        requirePhone(uid);
        Long productId = parseId(request.productId(), "商品");
        BigDecimal expectedPrice = MoneyUtil.of(request.expectedPrice());
        ProductEnums.Delivery delivery = ProductEnums.Delivery.parse(request.deliveryType());
        if (delivery == null) {
            throw BizException.paramInvalid("请选择交付方式");
        }
        String meetPlace = nullToEmpty(request.meetPlace()).trim();
        if (delivery == ProductEnums.Delivery.MEET && meetPlace.isEmpty()) {
            throw BizException.paramInvalid("面交请填写约见地点");
        }
        if (meetPlace.length() > 50) {
            throw BizException.paramInvalid("约见地点不能超过 50 字");
        }

        // 幂等快速路径：同一买家对同一商品已有未支付单时，直接返回那笔。
        // 这**不是**唯一性判断（唯一性仍由 uk_product_active 保证），而是为了「用户连点两次」
        // 不落到 2002「商品已下架或已售出」——因为第一次下单已把商品占成交易中，
        // 第二次如果先过状态校验就会被自己那笔单挡在门外，还会让用户以为商品被抢走了。
        Order reusable = orderMapper.selectReusableUnpaid(productId, uid);
        if (reusable != null && reusable.getPayExpireTime() != null
                && reusable.getPayExpireTime().isBefore(LocalDateTime.now())) {
            // 上一笔已经超时但还没被扫描任务关掉：先关掉它（把商品放回在售），再走正常下单
            payService.closeUnpaid(reusable, "超时未支付");
            reusable = null;
        }
        if (reusable != null) {
            log.info("重复下单命中未支付单 orderNo={} productId={}", reusable.getOrderNo(), productId);
            PayVO.PrepayAttempt attempt = payService.tryPrepay(reusable);
            return new OrderVO.CreateResult(String.valueOf(reusable.getId()), reusable.getOrderNo(),
                    TradeEnums.Status.of(reusable.getTradeStatus()).name(), reusable.getTotalAmount(),
                    reusable.getPayExpireTime(), remainSeconds(reusable.getPayExpireTime()),
                    attempt.payParams(), attempt.payParamsError());
        }

        Product product = requireBuyable(uid, schoolId, productId, expectedPrice);

        FeeQuote quote = PlatformFeeCalculator.quote(product.getPrice(),
                configService.feeRate(), configService.feeMin());
        if (quote.settle().compareTo(MIN_SETTLE) < 0) {
            // 正常情况被 mk.fee.min 与动态下限挡住了；这里兜底防配置被改坏后出现「卖家实收 0.05」
            throw new BizException(ErrorCode.PRODUCT_PRICE_TOO_LOW,
                    "售价过低，扣除服务费后卖家实收不足 ¥" + MIN_SETTLE.toPlainString());
        }

        int timeoutMinutes = payTimeoutMinutes();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime payExpire = now.plusMinutes(timeoutMinutes);

        Order order = new Order();
        order.setOrderNo(BizNoGenerator.orderNo());
        order.setSchoolId(schoolId);
        order.setProductId(product.getId());
        order.setBuyerId(uid);
        order.setSellerId(product.getSellerId());
        order.setProductTitle(product.getTitle());
        order.setProductCover(nullToEmpty(product.getCoverUrl()));
        order.setTotalAmount(quote.total());
        order.setPlatformFee(quote.fee());
        order.setSettleAmount(quote.settle());
        order.setFeeRate(configService.feeRate());
        order.setTradeStatus(TradeEnums.Status.WAIT_PAY.code());
        order.setPayStatus(TradeEnums.PayStatus.UNPAID.code());
        order.setContactName(request.contactName().trim());
        order.setContactPhoneCipher(contactCipher.encrypt(request.phone().trim()));
        order.setContactPhoneTail(ContactCipher.tailOf(request.phone().trim()));
        order.setDeliveryType(delivery.code());
        order.setMeetPlace(meetPlace);
        order.setRemark(nullToEmpty(request.remark()).trim());
        order.setPayExpireTime(payExpire);
        order.setConfirmType(TradeEnums.ConfirmType.NONE.code());

        Order created;
        try {
            created = txTemplate.execute(status -> {
                orderMapper.insert(order);
                // 第二道闸：商品必须同时在售 → 交易中。0 行说明刚被别人买走/下架
                if (productMapper.casLockForSale(product.getId()) == 0) {
                    throw new BizException(ErrorCode.ORDER_CONFLICT);
                }
                // 一个订单一行支付记录：回调时直接按 out_trade_no 命中，不用「找最新一行」
                Payment payment = new Payment();
                payment.setOrderId(order.getId());
                payment.setOutTradeNo(order.getOrderNo());
                payment.setAmount(order.getTotalAmount());
                paymentMapper.insert(payment);
                orderLogMapper.insert(OrderLog.of(order.getId(),
                        TradeEnums.Status.WAIT_PAY, TradeEnums.Status.WAIT_PAY,
                        TradeEnums.OperatorType.BUYER, uid, "提交订单"));
                return order;
            });
        } catch (DuplicateKeyException e) {
            return reuseOrConflict(uid, productId, e);
        }
        if (created == null) {
            throw new BizException(ErrorCode.ORDER_CONFLICT);
        }

        // 事务已提交：此时预支付失败也不会影响订单（用户仍可在订单列表点「去支付」）
        PayVO.PrepayAttempt attempt = payService.tryPrepay(created);
        log.info("创建订单 orderNo={} productId={} amount={} fee={} settle={} prepay={}",
                created.getOrderNo(), productId, created.getTotalAmount(), created.getPlatformFee(),
                created.getSettleAmount(), attempt.payParams() != null ? "ok" : attempt.payParamsError());

        return new OrderVO.CreateResult(String.valueOf(created.getId()), created.getOrderNo(),
                TradeEnums.Status.WAIT_PAY.name(), created.getTotalAmount(),
                created.getPayExpireTime(), remainSeconds(created.getPayExpireTime()),
                attempt.payParams(), attempt.payParamsError());
    }

    /**
     * 1062 分流：要么是「我自己重复点了」，要么是「被别人抢先」。
     *
     * <p>只认 {@code trade_status=0} 的同买家同商品单作为幂等命中。
     * 这时**不抛错**而是把那笔单原样返回（含新的支付参数），因为用户视角是「刚才那次成功了」，
     * 抛 3004 会让他以为被别人抢走、再去找别的商品。
     */
    private OrderVO.CreateResult reuseOrConflict(Long uid, Long productId, DuplicateKeyException e) {
        Order existing = orderMapper.selectReusableUnpaid(productId, uid);
        if (existing == null) {
            log.info("下单冲突（他人抢先） productId={} buyer={}", productId, uid);
            throw new BizException(ErrorCode.ORDER_CONFLICT);
        }
        log.info("重复下单，复用已有订单 orderNo={} productId={}", existing.getOrderNo(), productId);
        PayVO.PrepayAttempt attempt = payService.tryPrepay(existing);
        return new OrderVO.CreateResult(String.valueOf(existing.getId()), existing.getOrderNo(),
                TradeEnums.Status.of(existing.getTradeStatus()).name(), existing.getTotalAmount(),
                existing.getPayExpireTime(), remainSeconds(existing.getPayExpireTime()),
                attempt.payParams(), attempt.payParamsError());
    }

    /** 下单前置校验，全部只读。抽出来是因为 O01 与 O02 用的是同一套规则，只是错误码取舍不同 */
    private Product requireBuyable(Long uid, int schoolId, Long productId, BigDecimal expectedPrice) {
        Product product = productMapper.selectHeader(productId);
        if (product == null || ProductEnums.Status.of(product.getStatus()) == ProductEnums.Status.DELETED) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        if (product.getSellerId().equals(uid)) {
            throw new BizException(ErrorCode.PRODUCT_OWN);
        }
        if (!product.getSchoolId().equals(schoolId)) {
            throw new BizException(ErrorCode.SCHOOL_MISMATCH);
        }
        if (ProductEnums.Status.of(product.getStatus()) != ProductEnums.Status.ON_SALE) {
            throw new BizException(ErrorCode.PRODUCT_NOT_ON_SALE);
        }
        if (!MoneyUtil.eq(product.getPrice(), expectedPrice)) {
            // 卖家在下单瞬间改了价：必须让用户重新确认，不能悄悄按新价成交
            throw new BizException(ErrorCode.PRODUCT_PRICE_CHANGED);
        }
        return product;
    }

    // ---------------------------------------------------------------- O05 列表

    public OrderVO.ListResult list(Long uid, String roleParam, String statusParam, String cursor, Integer limit) {
        TradeEnums.Role role = TradeEnums.Role.parse(roleParam);
        List<Integer> statuses = parseStatusFilter(statusParam);
        int size = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);

        LocalDateTime cursorTime = null;
        Long cursorId = null;
        if (cursor != null && !cursor.isBlank()) {
            Map<String, String> payload = cursorCodec.decode(cursor);
            cursorTime = parseCursorTime(payload.get("t"));
            cursorId = parseCursorId(payload.get("i"));
        }

        List<OrderListRow> rows = orderMapper.selectPage(uid, role == TradeEnums.Role.BUY,
                statuses, cursorTime, cursorId, size + 1);
        boolean hasMore = rows.size() > size;
        List<OrderListRow> page = hasMore ? rows.subList(0, size) : rows;

        List<OrderVO.ListItem> items = new ArrayList<>(page.size());
        for (OrderListRow row : page) {
            TradeEnums.Status status = TradeEnums.Status.of(row.getTradeStatus());
            TradeEnums.Primary primary = TradeEnums.primaryActionOf(status, role);
            items.add(new OrderVO.ListItem(
                    row.getOrderNo(),
                    String.valueOf(row.getProductId()),
                    row.getProductTitle(),
                    nullToEmpty(row.getProductCover()),
                    row.getTotalAmount(),
                    status.name(),
                    status.label(),
                    new OrderVO.Counterparty(nullToEmpty(row.getCounterpartyNickname()),
                            nullToEmpty(row.getCounterpartyAvatar())),
                    row.getCreateTime(),
                    countdownOf(status, row.getPayExpireTime(), row.getAutoConfirmTime()),
                    new OrderVO.PrimaryAction(primary.actionName(), primary.text())));
        }

        String nextCursor = hasMore && !page.isEmpty()
                ? encodeCursor(page.get(page.size() - 1)) : null;
        return new OrderVO.ListResult(items, nextCursor, hasMore);
    }

    // ---------------------------------------------------------------- O06 详情

    public OrderVO.Detail detail(Long uid, String orderNo) {
        OrderDetailRow row = requireParticipant(orderNo, uid);
        TradeEnums.Role role = row.getBuyerId().equals(uid) ? TradeEnums.Role.BUY : TradeEnums.Role.SELL;
        TradeEnums.Status status = TradeEnums.Status.of(row.getTradeStatus());
        boolean paid = row.getPayStatus() != null && row.getPayStatus() == TradeEnums.PayStatus.PAID.code();

        // 服务费可见性：买家侧由 mk.fee.buyer.visible 决定，卖家恒可见
        boolean buyerFeeVisible = configService.getBool("mk.fee.buyer.visible", true);
        boolean feeVisible = role == TradeEnums.Role.SELL || buyerFeeVisible;
        BigDecimal platformFee = feeVisible ? row.getPlatformFee() : null;
        // 卖家实收永不返给买家：这是他人财务信息，与「配不配」无关
        BigDecimal settleAmount = role == TradeEnums.Role.SELL ? row.getSettleAmount() : null;
        String feeBearer = role == TradeEnums.Role.BUY && feeVisible ? "SELLER" : null;

        // 联系方式：**看的是对方**，不是自己。
        //   买家 → 卖家留在商品上的号码；卖家 → 买家下单时填的号码。
        // 档 4 这里只取了买家那份，导致买家详情页显示的是自己的手机号——
        // 字段有值、格式正确、接口 200，只有用买家账号真的点开订单才看得出来。
        // 展示一律脱敏（138****8000），完整号码只能走 O07（支付后 + 留痕）。
        byte[] counterpartCipher = role == TradeEnums.Role.BUY
                ? row.getProductContactCipher() : row.getContactPhoneCipher();
        String counterpartTail = role == TradeEnums.Role.BUY
                ? row.getProductContactTail() : row.getContactPhoneTail();
        String phone = paid && counterpartCipher != null
                ? maskPhone(contactCipher.decrypt(counterpartCipher)) : null;
        String contactName = role == TradeEnums.Role.BUY
                ? nullToEmpty(row.getSellerNickname()) : nullToEmpty(row.getContactName());

        ProductEnums.Cond cond = ProductEnums.Cond.of(row.getCondLevel());
        List<OrderVO.TimelineItem> timeline = timelineOf(row);
        TradeEnums.CountdownField field = status == TradeEnums.Status.WAIT_PAY
                ? TradeEnums.CountdownField.PAY_EXPIRE : TradeEnums.CountdownField.AUTO_CONFIRM;
        LocalDateTime deadline = status == TradeEnums.Status.WAIT_PAY
                ? row.getPayExpireTime() : row.getAutoConfirmTime();
        OrderVO.CountdownDetail countdown = deadline == null ? null
                : new OrderVO.CountdownDetail(field.fieldName(), remainSeconds(deadline), deadline);

        // 结算摘要只给卖家：买家看到「平台要转 44.10 给卖家」没有任何用处，反而是他人财务信息
        Settlement settlement = role == TradeEnums.Role.SELL
                ? settlementMapper.selectByOrderId(row.getId()) : null;

        // 退款摘要（档 6 起有数据）：订单走到退款中/已退款时展示最近一笔退款单
        Refund refund = refundMapper.selectLatestByOrderId(row.getId());

        return new OrderVO.Detail(
                row.getOrderNo(),
                role.name(),
                status.name(),
                status.label(),
                new OrderVO.ProductInfo(String.valueOf(row.getProductId()), row.getProductTitle(),
                        nullToEmpty(row.getProductCover()), cond.name(), cond.label()),
                new OrderVO.Amounts(row.getTotalAmount(), platformFee, settleAmount, feeVisible, feeBearer),
                new OrderVO.Contact(contactName, phone, nullToEmpty(counterpartTail)),
                counterpartyOf(row, role),
                ProductEnums.Delivery.of(row.getDeliveryType()).name(),
                nullToEmpty(row.getMeetPlace()),
                nullToEmpty(row.getRemark()),
                new OrderVO.Proof(orderMapper.selectProofUrls(row.getId()), row.getDeliverTime()),
                timeline,
                countdown,
                TradeEnums.actionsOf(status, role).stream().map(Enum::name).toList(),
                refundBriefOf(refund),
                settlementBriefOf(settlement),
                row.getCreateTime());
    }

    // ---------------------------------------------------------------- O08 取消

    /**
     * 买家取消未支付订单。
     *
     * <p>已支付的订单不能在这里取消（必须走退款）：{@code 3002} 并提示引导。
     * 复用 {@code PayService.closeUnpaid} 是因为「订单置取消 + 商品回在售 + 写日志 + 关微信单」
     * 这四步在「超时关闭」和「用户取消」两条路径上必须完全一致，不能各写一遍。
     */
    public OrderVO.CancelResult cancel(Long uid, String orderNo, String reasonParam) {
        Order order = orderMapper.selectByNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!order.getBuyerId().equals(uid)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        TradeEnums.Status status = TradeEnums.Status.of(order.getTradeStatus());
        if (status != TradeEnums.Status.WAIT_PAY) {
            if (order.getPayStatus() != null && order.getPayStatus() == TradeEnums.PayStatus.PAID.code()) {
                throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL, "订单已支付，请申请退款");
            }
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
        }
        TradeEnums.CancelReason reason = TradeEnums.CancelReason.parse(reasonParam);
        boolean closed = payService.closeUnpaid(order, "买家取消：" + reason.text(),
                TradeEnums.OperatorType.BUYER, uid);
        if (!closed) {
            // CAS 失败：并发下已被超时任务关闭或用户连点
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
        }
        return new OrderVO.CancelResult(TradeEnums.Status.CANCELED.name(),
                ProductEnums.Status.ON_SALE.name());
    }

    // ---------------------------------------------------------------- O07 查看对方联系方式

    /**
     * 查看对方手机号（完整明文）。
     *
     * <p>与 {@link #detail} 的区别：详情页只给脱敏号码（{@code 138****8000}），
     * 想看完整号必须走这个接口——因为这里**会留痕**。
     * 这个设计解决的是二手交易里最常见的纠纷场景：「他看了我号码之后一直骚扰我」。
     * 没有留痕，平台连「他看过」都无法确认。
     *
     * @throws BizException {@code 3008} 未支付；{@code 1004} 对方没留手机号
     */
    public OrderVO.ContactView viewContact(Long uid, String orderNo) {
        OrderDetailRow row = requireParticipant(orderNo, uid);
        boolean paid = row.getPayStatus() != null && row.getPayStatus() == TradeEnums.PayStatus.PAID.code();
        if (!paid) {
            throw new BizException(ErrorCode.ORDER_CONTACT_LOCKED);
        }
        TradeEnums.Role role = row.getBuyerId().equals(uid) ? TradeEnums.Role.BUY : TradeEnums.Role.SELL;
        byte[] cipher = role == TradeEnums.Role.BUY
                ? row.getProductContactCipher() : row.getContactPhoneCipher();
        Long viewedId = role == TradeEnums.Role.BUY ? row.getSellerId() : row.getBuyerId();
        String name = role == TradeEnums.Role.BUY
                ? nullToEmpty(row.getSellerNickname()) : nullToEmpty(row.getContactName());
        if (cipher == null) {
            // 卖家可以不在商品上留手机号（只留微信/QQ），这不是错误数据，只是这条路走不通
            throw new BizException(ErrorCode.NOT_FOUND, "对方未留下手机号，请通过微信或站内消息联系");
        }
        String phone = contactCipher.decrypt(cipher);
        try {
            contactViewLogMapper.order(row.getId(), uid, viewedId);
        } catch (RuntimeException e) {
            // 留痕失败不拦用户：号码已经解出来了，此时报错毫无收益，
            // 但必须 ERROR 级别落日志——它意味着这张表的写入坏了，争议时没有证据
            log.error("联系方式查看留痕失败 orderNo={} viewer={}", orderNo, uid, e);
        }
        log.info("查看对方联系方式 orderNo={} viewer={} viewed={}", orderNo, uid, viewedId);
        return new OrderVO.ContactView(phone, name);
    }

    // ---------------------------------------------------------------- O09 上传交付凭证

    /**
     * 卖家上传交付凭证：{@code 待交付(1) → 待确认收货(2)}，同时开启 72 小时自动确认倒计时。
     *
     * <p><b>凭证不是「可选项」</b>：没有凭证，买家点「确认收货」时就只有口头承诺可依据，
     * 争议时平台无法判断是否真的交付过。所以这个动作既是状态推进，也是举证材料的采集点。
     *
     * <p>幂等：{@code trade_status} 已是 2 时直接返回当前状态（{@code code=0}），不重复落图。
     * 弱网下用户会连点三次，报错只会让他以为没提交成功。
     */
    public OrderVO.ProofResult uploadProof(Long uid, String orderNo, OrderRequest.Proof request) {
        Order order = orderMapper.selectByNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!order.getSellerId().equals(uid)) {
            // 买家是参与方但角色不对（1003），路人不是参与方（3006）——两种要分开，
            // 否则等于告诉路人「这个单号存在」
            if (order.getBuyerId().equals(uid)) {
                throw new BizException(ErrorCode.FORBIDDEN, "仅卖家可上传交付凭证");
            }
            throw new BizException(ErrorCode.ORDER_NOT_PARTICIPANT);
        }
        List<String> images = normalizeProofImages(request.images());
        TradeEnums.Status status = TradeEnums.Status.of(order.getTradeStatus());
        if (status == TradeEnums.Status.WAIT_CONFIRM) {
            return new OrderVO.ProofResult(status.name(), order.getDeliverTime(),
                    order.getAutoConfirmTime(), remainSeconds(order.getAutoConfirmTime()));
        }
        if (status != TradeEnums.Status.WAIT_DELIVER) {
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
        }

        int hours = Math.max(1, configService.getInt("mk.order.auto.confirm.hours", 72));
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime autoConfirmAt = now.plusHours(hours);
        String note = request.note() == null || request.note().isBlank()
                ? "卖家已交付" : request.note().trim();

        Boolean applied = txTemplate.execute(txStatus -> {
            if (orderMapper.casDeliver(order.getId(), now, autoConfirmAt) == 0) {
                return false;
            }
            orderMapper.insertProofs(order.getId(), images);
            orderLogMapper.insert(OrderLog.of(order.getId(),
                    TradeEnums.Status.WAIT_DELIVER, TradeEnums.Status.WAIT_CONFIRM,
                    TradeEnums.OperatorType.SELLER, uid, note));
            return true;
        });
        if (!Boolean.TRUE.equals(applied)) {
            // CAS 失败：并发下状态已经变了（比如刚好被自动确认/退款流程推进）
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
        }
        notifyQuietly(order.getBuyerId(), "卖家已交付",
                "「" + order.getProductTitle() + "」卖家已上传交付凭证，确认无误后请点「确认收货」", order.getId());
        log.info("上传交付凭证 orderNo={} images={} autoConfirmAt={}", orderNo, images.size(), autoConfirmAt);
        return new OrderVO.ProofResult(TradeEnums.Status.WAIT_CONFIRM.name(), now, autoConfirmAt,
                remainSeconds(autoConfirmAt));
    }

    // ---------------------------------------------------------------- O10 确认收货

    /**
     * 买家确认收货 —— <b>MARKET 唯一的完成入口</b>。
     *
     * <p>为什么卖家绝不能确认：卖家和买家可以是同一个人控制的账号（自买自卖刷单），
     * 也可能为了「赶快拿钱」在没交付的情况下点完成。钱一旦转到卖家零钱，
     * 平台只能靠人工追回。所以这条规则写死在 Service 和状态机两处。
     *
     * @param confirmed 前端二次弹窗的勾选结果；false/缺失一律 1001
     */
    public OrderVO.ConfirmResult confirm(Long uid, String orderNo, Boolean confirmed) {
        Order order = orderMapper.selectByNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (order.getBuyerId().equals(uid)) {
            if (!Boolean.TRUE.equals(confirmed)) {
                throw BizException.paramInvalid("请先确认已收到商品");
            }
            return confirmInternal(order, TradeEnums.ConfirmType.MANUAL, uid);
        }
        if (order.getSellerId().equals(uid)) {
            throw new BizException(ErrorCode.FORBIDDEN, "确认收货只能由买家操作");
        }
        throw new BizException(ErrorCode.ORDER_NOT_PARTICIPANT);
    }

    /**
     * 确认收货（手动与自动共用）。**这是整个项目最重的一段代码**：它同时改订单、改商品、
     * 建结算单并真的把钱转出去。
     *
     * <p>三段式，顺序不能动：
     * <ol>
     *   <li><b>事务内</b>：订单 2→3、商品 2→3、写日志、建结算单（{@code uk_order} 幂等）；</li>
     *   <li><b>事务外</b>：调微信转账。HTTP 绝不放在事务里——转账超时 10 秒，
     *       事务会一直攥着订单行锁，别人连订单详情都打不开；</li>
     *   <li><b>失败不回滚</b>：转账失败只把结算单标成「重试中/转人工」，
     *       订单仍然是「已完成」——货已经交了，这是事实。</li>
     * </ol>
     */
    private OrderVO.ConfirmResult confirmInternal(Order order, TradeEnums.ConfirmType type, Long operatorId) {
        TradeEnums.Status status = TradeEnums.Status.of(order.getTradeStatus());
        if (status == TradeEnums.Status.FINISHED) {
            // 幂等：弱网重试、自动确认与手动确认撞车时都走这里，不报错也不能重复建结算
            Settlement existing = settlementMapper.selectByOrderId(order.getId());
            log.info("重复确认收货，返回当前结果 orderNo={} confirmType={}", order.getOrderNo(), order.getConfirmType());
            return new OrderVO.ConfirmResult(status.name(), order.getFinishTime(),
                    TradeEnums.ConfirmType.of(order.getConfirmType()).apiName(), settlementBriefOf(existing));
        }
        if (status != TradeEnums.Status.WAIT_CONFIRM) {
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
        }

        LocalDateTime now = LocalDateTime.now();
        boolean auto = type == TradeEnums.ConfirmType.AUTO;
        int hours = Math.max(1, configService.getInt("mk.order.auto.confirm.hours", 72));
        String remark = auto ? "系统自动确认收货（卖家交付后 " + hours + " 小时）" : "买家确认收货";

        Settlement settlement = txTemplate.execute(txStatus -> {
            if (orderMapper.casFinish(order.getId(), now, type.code()) == 0) {
                return null;
            }
            if (productMapper.casSold(order.getProductId(), now) == 0) {
                // 商品可能已被退款流程放回在售、或被后台下架。订单仍然要完成
                log.warn("确认收货时商品状态已不是交易中 orderNo={} productId={}",
                        order.getOrderNo(), order.getProductId());
            }
            orderLogMapper.insert(OrderLog.of(order.getId(),
                    TradeEnums.Status.WAIT_CONFIRM, TradeEnums.Status.FINISHED,
                    auto ? TradeEnums.OperatorType.SYSTEM : TradeEnums.OperatorType.BUYER,
                    operatorId, remark));
            return settlementService.createOnFinish(order);
        });

        if (settlement == null) {
            // CAS 落空：别的线程刚完成（自动确认与手动确认同秒到达是最常见的情况）
            Settlement fresh = settlementMapper.selectByOrderId(order.getId());
            if (fresh == null) {
                throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL);
            }
            Order latest = orderMapper.selectById(order.getId());
            return new OrderVO.ConfirmResult(TradeEnums.Status.of(latest.getTradeStatus()).name(),
                    latest.getFinishTime(),
                    TradeEnums.ConfirmType.of(latest.getConfirmType()).apiName(),
                    settlementBriefOf(fresh));
        }

        Settlement after;
        try {
            after = settlementService.transfer(settlement);
        } catch (RuntimeException e) {
            log.error("确认收货后发起转账异常 orderNo={} billNo={}", order.getOrderNo(), settlement.getOutBillNo(), e);
            after = settlementMapper.selectByOrderId(order.getId());
        }
        notifyQuietly(order.getSellerId(), "买家已确认收货",
                auto ? "「" + order.getProductTitle() + "」已自动确认收货，货款将转入你的微信零钱"
                        : "「" + order.getProductTitle() + "」已完成交易，货款将转入你的微信零钱",
                order.getId());
        log.info("订单完成 orderNo={} type={} settleAmount={} settlementStatus={}",
                order.getOrderNo(), type, order.getSettleAmount(),
                after == null ? "null" : after.getStatus());
        return new OrderVO.ConfirmResult(TradeEnums.Status.FINISHED.name(), now, type.apiName(),
                settlementBriefOf(after));
    }

    /**
     * 扫描并自动确认到期的订单（供定时任务调用）。
     *
     * <p>为什么必须有：买家收到货后就再也不打开小程序了——这是常态，不是异常。
     * 没有自动确认，卖家的钱会永远停在平台账上，而这正是二手交易里最容易引发投诉的点。
     *
     * @return 本次确认的订单数
     */
    public int autoConfirmBatch(int limit) {
        List<Order> due = orderMapper.selectDueToConfirm(LocalDateTime.now(), limit);
        int confirmed = 0;
        for (Order order : due) {
            try {
                confirmInternal(order, TradeEnums.ConfirmType.AUTO, null);
                confirmed++;
            } catch (BizException e) {
                // 状态已被别的路径推进（买家手动确认 / 申请退款）：跳过，不刷错误日志
                log.info("自动确认跳过 orderNo={} msg={}", order.getOrderNo(), e.getMessage());
            } catch (RuntimeException e) {
                // 单笔失败不中断整批，否则一笔坏数据会让后面所有订单永远扫不到（原项目卡单 29 天）
                log.error("自动确认失败 orderNo={}", order.getOrderNo(), e);
            }
        }
        return confirmed;
    }

    // ---------------------------------------------------------------- O11 日志

    public OrderVO.LogResult logs(Long uid, String orderNo) {
        OrderDetailRow row = requireParticipant(orderNo, uid);
        List<OrderVO.LogItem> items = new ArrayList<>();
        for (OrderLog log : orderLogMapper.selectByOrderId(row.getId())) {
            items.add(new OrderVO.LogItem(
                    TradeEnums.Status.of(log.getFromStatus()).name(),
                    TradeEnums.Status.of(log.getToStatus()).name(),
                    TradeEnums.OperatorType.of(log.getOperatorType()).name(),
                    nullToEmpty(log.getRemark()),
                    log.getCreateTime()));
        }
        return new OrderVO.LogResult(items);
    }

    // ---------------------------------------------------------------- 定时任务入口

    /**
     * 扫描并关闭超时未支付订单（供定时任务调用）。
     *
     * <p>即使没有定时任务，O04 查单与 O03 重新发起支付也会惰性关闭，
     * 所以这里失败最多让「商品晚几分钟回到在售」，不会卡死交易。
     *
     * @return 关闭数量
     */
    public int closeExpiredBatch(int limit) {
        List<Order> expired = orderMapper.selectExpiredUnpaid(LocalDateTime.now(), limit);
        int closed = 0;
        for (Order order : expired) {
            try {
                if (payService.closeUnpaid(order, "超时未支付")) {
                    closed++;
                }
            } catch (RuntimeException e) {
                // 单笔失败不能中断整批：否则一笔坏数据会让后面所有订单永远扫不到（原项目卡单 29 天）
                log.error("关闭超时订单失败 orderNo={}", order.getOrderNo(), e);
            }
        }
        return closed;
    }

    // ---------------------------------------------------------------- 内部

    private OrderDetailRow requireParticipant(String orderNo, Long uid) {
        OrderDetailRow row = orderMapper.selectDetail(orderNo);
        if (row == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!row.getBuyerId().equals(uid) && !row.getSellerId().equals(uid)) {
            throw new BizException(ErrorCode.ORDER_NOT_PARTICIPANT);
        }
        return row;
    }

    private OrderVO.Counterparty counterpartyOf(OrderDetailRow row, TradeEnums.Role role) {
        return role == TradeEnums.Role.BUY
                ? new OrderVO.Counterparty(nullToEmpty(row.getSellerNickname()), nullToEmpty(row.getSellerAvatar()))
                : new OrderVO.Counterparty(nullToEmpty(row.getBuyerNickname()), nullToEmpty(row.getBuyerAvatar()));
    }

    /**
     * 详情页 timeline：读 {@code ct_order_log}，按 id 升序。
     *
     * <p>{@code text} 优先用日志里的 {@code remark}（人话，含取消原因），
     * 为空才回落到状态映射——这样「买家取消：不想要了」能原样显示，
     * 而不是千篇一律的「订单取消」。
     */
    private List<OrderVO.TimelineItem> timelineOf(OrderDetailRow row) {
        List<OrderVO.TimelineItem> items = new ArrayList<>();
        for (OrderLog log : orderLogMapper.selectByOrderId(row.getId())) {
            TradeEnums.Status to = TradeEnums.Status.of(log.getToStatus());
            String text = log.getRemark() == null || log.getRemark().isBlank()
                    ? timelineTextOf(to) : log.getRemark();
            items.add(new OrderVO.TimelineItem(to.name(), text, log.getCreateTime()));
        }
        return items;
    }

    private static String timelineTextOf(TradeEnums.Status status) {
        return switch (status) {
            case WAIT_PAY -> "提交订单";
            case WAIT_DELIVER -> "支付成功";
            case WAIT_CONFIRM -> "卖家已交付";
            case FINISHED -> "交易完成";
            case REFUNDING -> "退款处理中";
            case REFUNDED -> "已退款";
            case CANCELED -> "订单取消";
        };
    }

    /**
     * 列表倒计时。只有「待支付」与「待确认收货」有时间压力，其余返回 {@code null}
     * （契约要求空用 null 而不是 0，前端据此决定是否渲染倒计时）。
     */
    private static OrderVO.Countdown countdownOf(TradeEnums.Status status,
                                                 LocalDateTime payExpire, LocalDateTime autoConfirm) {
        return switch (status) {
            case WAIT_PAY -> payExpire == null ? null
                    : new OrderVO.Countdown(TradeEnums.CountdownField.PAY_EXPIRE.fieldName(),
                    remainSeconds(payExpire));
            case WAIT_CONFIRM -> autoConfirm == null ? null
                    : new OrderVO.Countdown(TradeEnums.CountdownField.AUTO_CONFIRM.fieldName(),
                    remainSeconds(autoConfirm));
            default -> null;
        };
    }

    /**
     * {@code status} 过滤参数 → 状态码列表。
     *
     * <p>{@code REFUNDING} 是**一组**（退款中 5 + 已退款 6）而不是一个码：
     * 用户点「退款中」这个 tab 时，退款完成的订单也应该留在里面，
     * 否则订单一退款成功就从列表消失，用户会以为「退款没成功、订单没了」。
     */
    private static List<Integer> parseStatusFilter(String param) {
        if (param == null || param.isBlank()) {
            return List.of();
        }
        String name = param.trim().toUpperCase(java.util.Locale.ROOT);
        return switch (name) {
            case "WAIT_PAY" -> List.of(TradeEnums.Status.WAIT_PAY.code());
            case "WAIT_DELIVER" -> List.of(TradeEnums.Status.WAIT_DELIVER.code());
            case "WAIT_CONFIRM" -> List.of(TradeEnums.Status.WAIT_CONFIRM.code());
            case "FINISHED" -> List.of(TradeEnums.Status.FINISHED.code());
            case "REFUNDING" -> List.of(TradeEnums.Status.REFUNDING.code(), TradeEnums.Status.REFUNDED.code());
            default -> throw BizException.paramInvalid("status 取值不合法");
        };
    }

    /**
     * 游标 = {@code (create_time, id)}。排序键是 {@code id} 而不是 {@code order_no}：
     * 字符串排序靠字典序，与「新旧」无关。
     *
     * <p>列表行本身不展示 id，所以 SQL 里额外查了一列 {@code o.id AS cursor_id}
     * 专供游标使用——这是唯一一处「查了但不出参」的字段，注释在这里说明来源，避免被人当无用列删掉。
     */
    private String encodeCursor(OrderListRow last) {
        Map<String, String> payload = new LinkedHashMap<>();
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

    private static Long parseId(String raw, String what) {
        if (raw == null || raw.isBlank()) {
            throw BizException.paramInvalid("缺少" + what + " ID");
        }
        try {
            long id = Long.parseLong(raw.trim());
            if (id <= 0) {
                throw BizException.paramInvalid(what + " ID 不合法");
            }
            return id;
        } catch (NumberFormatException e) {
            throw BizException.paramInvalid(what + " ID 不合法");
        }
    }

    private int requireSchoolId(Integer tokenSchoolId) {
        if (tokenSchoolId == null || tokenSchoolId <= 0) {
            throw new BizException(ErrorCode.SCHOOL_NOT_SELECTED);
        }
        return tokenSchoolId;
    }

    /**
     * v1.3 真用户门槛：微信登录只代表「微信里有这个人」，
     * 手机号授权才把身份锚定到一个可追责的真实主体（一号一手机，uk_phone_hash）。
     * 下单/发布前调用；未绑号抛 1108，前端引导去绑号。
     */
    private void requirePhone(Long uid) {
        String phoneHash = userMapper.selectPhoneHash(uid);
        if (phoneHash == null || phoneHash.isBlank()) {
            throw new BizException(ErrorCode.PHONE_REQUIRED);
        }
    }

    private int payTimeoutMinutes() {
        int minutes = configService.getInt("mk.order.pay.timeout.minutes", 30);
        // 配置被改成 0 或负数时回落默认值：支付时限为 0 会让所有订单立刻过期，等于全站不能下单
        return minutes > 0 ? minutes : 30;
    }

    private static int remainSeconds(LocalDateTime deadline) {
        if (deadline == null) {
            return 0;
        }
        long sec = Duration.between(LocalDateTime.now(), deadline).getSeconds();
        return (int) Math.max(0, sec);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /**
     * 凭证图地址校验。
     *
     * <p>只做两种形态：站内相对路径（{@code /mk/upload/...}，U01 的返回值）与 http(s) 绝对地址
     * （以后换 CDN 时用）。**不校验前缀是不是 {@code /mk/upload/}**：前缀是配置项
     * （{@code cm.upload.url-prefix}），写死在代码里等于埋一个「改配置就上传不了凭证」的坑。
     *
     * <p>拦住的是一类具体问题：卖家传 {@code javascript:} 或任意外链进来，
     * 买家在凭证九宫格里点到就会跳走；这些都不是凭证图。
     */
    static List<String> normalizeProofImages(List<String> images) {
        if (images == null || images.isEmpty() || images.size() > 3) {
            throw new BizException(ErrorCode.ORDER_PROOF_INVALID);
        }
        List<String> normalized = new ArrayList<>(images.size());
        for (String raw : images) {
            String url = raw == null ? "" : raw.trim();
            if (url.isEmpty() || url.length() > 255
                    || !(url.startsWith("/") || url.startsWith("https://") || url.startsWith("http://"))) {
                throw new BizException(ErrorCode.ORDER_PROOF_INVALID, "凭证图片地址不合法，请重新上传");
            }
            normalized.add(url);
        }
        return normalized;
    }

    /**
     * 手机号脱敏：{@code 13800138000 → 138****8000}。
     *
     * <p>详情页只给脱敏号（契约示例本身就是脱敏格式），完整号必须走 O07 并留痕。
     * 这样「看一眼订单」不会泄露号码，「要联系对方」才留证据。
     */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private static OrderVO.SettlementBrief settlementBriefOf(Settlement settlement) {
        if (settlement == null) {
            return null;
        }
        return new OrderVO.SettlementBrief(
                TradeEnums.SettleStatus.of(settlement.getStatus()).apiName(),
                settlement.getAmount(),
                settlement.getArriveTime());
    }

    private static OrderVO.RefundBrief refundBriefOf(Refund refund) {
        if (refund == null) {
            return null;
        }
        TradeEnums.RefundStatus status = TradeEnums.RefundStatus.of(refund.getStatus());
        return new OrderVO.RefundBrief(refund.getRefundNo(), status.apiName(), status.label(),
                refund.getAmount(), refund.getCreateTime());
    }

    /** 站内消息：失败只记日志。消息是触达手段，不能因为一条消息写失败就把完成/交付回滚 */
    private void notifyQuietly(Long userId, String title, String content, Long orderId) {
        try {
            messageMapper.trade(userId, title, content, "ORDER", orderId);
        } catch (RuntimeException e) {
            log.warn("订单消息写入失败（忽略） orderId={} title={}", orderId, title, e);
        }
    }
}
