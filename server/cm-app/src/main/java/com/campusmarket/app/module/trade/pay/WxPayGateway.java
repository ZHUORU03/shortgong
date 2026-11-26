package com.campusmarket.app.module.trade.pay;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wechat.pay.java.core.Config;
import com.wechat.pay.java.core.RSAPublicKeyConfig;
import com.wechat.pay.java.core.exception.ServiceException;
import com.wechat.pay.java.core.exception.ValidationException;
import com.wechat.pay.java.core.http.Constant;
import com.wechat.pay.java.core.http.DefaultHttpClientBuilder;
import com.wechat.pay.java.core.http.HttpClient;
import com.wechat.pay.java.core.http.HttpHeaders;
import com.wechat.pay.java.core.http.HttpMethod;
import com.wechat.pay.java.core.http.HttpRequest;
import com.wechat.pay.java.core.http.JsonRequestBody;
import com.wechat.pay.java.core.http.MediaType;
import com.wechat.pay.java.core.notification.NotificationConfig;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RequestParam;
import com.wechat.pay.java.core.notification.RSAPublicKeyNotificationConfig;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.Amount;
import com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest;
import com.wechat.pay.java.service.payments.jsapi.model.Payer;
import com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest;
import com.wechat.pay.java.service.payments.jsapi.model.PrepayWithRequestPaymentResponse;
import com.wechat.pay.java.service.payments.jsapi.model.QueryOrderByOutTradeNoRequest;
import com.wechat.pay.java.service.payments.model.Transaction;
import com.wechat.pay.java.service.refund.RefundService;
import com.wechat.pay.java.service.refund.model.AmountReq;
import com.wechat.pay.java.service.refund.model.CreateRequest;
import com.wechat.pay.java.service.refund.model.RefundNotification;
import com.wechat.pay.java.service.refund.model.QueryByOutRefundNoRequest;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 微信支付（JSAPI + 商家转账）网关。**唯一**直接接触微信支付 SDK 的地方。
 *
 * <p>把它单独隔出来的原因：SDK 的模型类（{@code Transaction}、{@code PrepayRequest}）一旦
 * 出现在 Controller / Service 里，未来换 SDK 或换支付渠道就要全库改；而这里对接的动作有限
 * （下单、查单、关单、解析回调、发起转账、查转账单、解析转账回调），面足够窄。
 *
 * <p><b>用的是「微信支付公钥」模式（{@code RSAPublicKeyConfig}），不是「平台证书」模式</b>。
 * 该商户实测 {@code GET /v3/certificates} 返回 {@code RESOURCE_NOT_EXISTS}，
 * 说明已切公钥模式；如果照抄官方示例用 {@code RSAAutoCertificateConfig}，
 * 启动时下载证书就会失败，整个应用起不来。
 *
 * <h3>商家转账为什么要手写 HTTP</h3>
 * SDK 0.2.17 里没有「商家转账」的服务类（只有已废弃的 {@code transferbatch} 批量转账）。
 * 但 SDK 的 {@code HttpClient} 已经把**签名、应答验签、超时、错误码**都做好了，
 * 所以这里只补「拼 URL + 拼 JSON + 拿 JsonObject」，不自己实现签名——
 * 自己签一次的代价是每个报文都可能签错，且错在线上才被发现。
 *
 * <p>应答类型用的是字段名与微信 JSON **逐字相同的内部 POJO**（{@code out_bill_no} 这种下划线命名）。
 * 原因是 SDK 内部用 Gson 反序列化且未开启字段名策略，写驼峰会静默解析成 null。
 * 宁可牺牲命名风格，也不要「接口返回 200 但状态字段是 null」这种查一整天的 bug。
 *
 * <h3>降级策略</h3>
 * {@code cm.pay.enabled=false}（本地开发、未开通支付的环境）时：
 * <ul>
 *   <li>不初始化 SDK，<b>不带任何证书也能启动</b>；</li>
 *   <li>下单照常成功（订单与商品状态都落库），只是拿不到 {@code payParams}——</li>
 *       前端拿到 {@code payParamsError} 文案。这保证了「业务链路」与「支付通道」解耦：
 *       支付通道故障时用户仍能下单、卖家仍能看到订单，恢复后补付即可。</li>
 * </ul>
 *
 * <p>{@code enabled=true} 但配置缺失时**故意让应用启动失败**：支付相关配置错一个字段，
 * 后果是「用户点了支付没反应」或「钱收到了但回调验签失败」，这种错必须在部署时暴露，
 * 而不是等第一个真实支付。
 */
@Component
public class WxPayGateway {

    private static final Logger log = LoggerFactory.getLogger(WxPayGateway.class);

    /** 只用于拼转账报文；SDK 内部用 Gson，两边互不影响 */
    private static final ObjectMapper JSON = new ObjectMapper();

    /** 微信 {@code time_expire} 要求 RFC3339 带时区偏移，且必须是东八区 */
    private static final DateTimeFormatter RFC3339 = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
    private static final ZoneOffset CN = ZoneOffset.ofHours(8);

    private final boolean enabled;
    private final String appId;
    private final String mchId;
    private final String mchSerialNo;
    private final String privateKeyPath;
    private final String apiV3Key;
    private final String publicKeyId;
    private final String publicKeyPath;
    private final String payNotifyUrl;
    private final String refundNotifyUrl;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    /** 转账场景：必须先在「商户平台-产品中心-商家转账」申请通过，未申请时下单必失败 */
    private final String transferSceneId;
    private final String transferSceneInfoType;
    private final String transferSceneInfoContent;
    /** 多组场景报备：{@code 信息类型=信息内容;信息类型=信息内容}；1005 场景需要两组 */
    private final String transferSceneReportInfos;
    private final String transferNotifyUrl;
    /** 授权结果回调地址（{@code user-confirm-authorization} 的 authorization_notify_url） */
    private final String transferAuthNotifyUrl;
    private final String apiBaseUrl;

    private JsapiServiceExtension jsapi;
    private RefundService refundService;
    private NotificationParser notifyParser;
    /** 商家转账走通用 HTTP，复用一个客户端（内含连接池） */
    private HttpClient httpClient;

    public WxPayGateway(@Value("${cm.pay.enabled:false}") boolean enabled,
                        @Value("${cm.wechat.appid:}") String appId,
                        @Value("${cm.pay.mch-id:}") String mchId,
                        @Value("${cm.pay.mch-serial-no:}") String mchSerialNo,
                        @Value("${cm.pay.private-key-path:}") String privateKeyPath,
                        @Value("${cm.pay.api-v3-key:}") String apiV3Key,
                        @Value("${cm.pay.public-key-id:}") String publicKeyId,
                        @Value("${cm.pay.public-key-path:}") String publicKeyPath,
                        @Value("${cm.pay.pay-notify-url:}") String payNotifyUrl,
                        @Value("${cm.pay.refund-notify-url:}") String refundNotifyUrl,
                        @Value("${cm.pay.transfer-scene-id:}") String transferSceneId,
                        @Value("${cm.pay.transfer-scene-info-type:}") String transferSceneInfoType,
                        @Value("${cm.pay.transfer-scene-info-content:}") String transferSceneInfoContent,
                        @Value("${cm.pay.transfer-scene-report-infos:}") String transferSceneReportInfos,
                        @Value("${cm.pay.transfer-notify-url:}") String transferNotifyUrl,
                        @Value("${cm.pay.transfer-auth-notify-url:}") String transferAuthNotifyUrl,
                        @Value("${cm.pay.api-base-url:https://api.mch.weixin.qq.com}") String apiBaseUrl,
                        @Value("${cm.pay.connect-timeout-ms:3000}") int connectTimeoutMs,
                        @Value("${cm.pay.read-timeout-ms:10000}") int readTimeoutMs) {
        this.enabled = enabled;
        this.appId = appId;
        this.mchId = mchId;
        this.mchSerialNo = mchSerialNo;
        this.privateKeyPath = privateKeyPath;
        this.apiV3Key = apiV3Key;
        this.publicKeyId = publicKeyId;
        this.publicKeyPath = publicKeyPath;
        this.payNotifyUrl = payNotifyUrl;
        this.refundNotifyUrl = refundNotifyUrl;
        this.transferSceneId = transferSceneId;
        this.transferSceneInfoType = transferSceneInfoType;
        this.transferSceneInfoContent = transferSceneInfoContent;
        this.transferSceneReportInfos = transferSceneReportInfos;
        this.transferNotifyUrl = transferNotifyUrl;
        this.transferAuthNotifyUrl = transferAuthNotifyUrl;
        this.apiBaseUrl = apiBaseUrl.endsWith("/") ? apiBaseUrl.substring(0, apiBaseUrl.length() - 1) : apiBaseUrl;
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
    }

    @PostConstruct
    void init() {
        if (!enabled) {
            log.info("微信支付未启用（cm.pay.enabled=false）：下单照常，但不会返回支付参数");
            return;
        }
        require("cm.wechat.appid", appId);
        require("cm.pay.mch-id", mchId);
        require("cm.pay.mch-serial-no", mchSerialNo);
        require("cm.pay.private-key-path", privateKeyPath);
        require("cm.pay.api-v3-key", apiV3Key);
        require("cm.pay.public-key-id", publicKeyId);
        require("cm.pay.public-key-path", publicKeyPath);
        require("cm.pay.pay-notify-url", payNotifyUrl);

        // 一个 config 同时用于「请求签名」和「应答验签」：公钥模式下一个对象就够
        Config config = new RSAPublicKeyConfig.Builder()
                .merchantId(mchId)
                .privateKeyFromPath(privateKeyPath)
                .merchantSerialNumber(mchSerialNo)
                .apiV3Key(apiV3Key)
                .publicKeyFromPath(publicKeyPath)
                .publicKeyId(publicKeyId)
                .build();
        HttpClient httpClient = new DefaultHttpClientBuilder()
                .config(config)
                .connectTimeoutMs(connectTimeoutMs)
                .readTimeoutMs(readTimeoutMs)
                .build();
        this.httpClient = httpClient;
        this.jsapi = new JsapiServiceExtension.Builder().config(config).httpClient(httpClient).build();
        this.refundService = new RefundService.Builder().config(config).httpClient(httpClient).build();

        // 回调解析单独一份配置：它只需要「验签 + 解密」，不需要商户私钥
        NotificationConfig notifyConfig = new RSAPublicKeyNotificationConfig.Builder()
                .publicKeyFromPath(publicKeyPath)
                .publicKeyId(publicKeyId)
                .apiV3Key(apiV3Key)
                .build();
        this.notifyParser = new NotificationParser(notifyConfig);

        log.info("微信支付已启用 mchId={} publicKeyId={} notifyUrl={}", mchId, publicKeyId, payNotifyUrl);
        if (transferSceneId == null || transferSceneId.isBlank()) {
            // 不阻塞启动：没有场景 ID 业务照样能跑到「确认收货」，只是结算会转人工。
            // 但必须显式告警，否则上线后第一笔确认收货才发现「钱转不出去」
            log.warn("商家转账场景未配置（WX_TRANSFER_SCENE_ID 为空）：确认收货后结算将直接转人工，不会自动转账");
        } else if (transferNotifyUrl == null || transferNotifyUrl.isBlank()) {
            log.warn("商家转账场景={} 但未配置 WX_TRANSFER_NOTIFY_URL：到账只能靠用户点「确认收款」后主动查单", transferSceneId);
        }
        if (transferSceneId != null && !transferSceneId.isBlank()
                && (transferAuthNotifyUrl == null || transferAuthNotifyUrl.isBlank())) {
            // 没有授权回调，授权会一直停在「授权中」；主动查询只能兜底，不能替代通知
            log.warn("未配置 WX_TRANSFER_AUTH_NOTIFY_URL：免确认收款授权将只能靠主动查询刷新状态");
        }
    }

    public boolean enabled() {
        return enabled && jsapi != null;
    }

    /**
     * 转账能力是否可用：支付开关 + 公钥 + 转账场景缺一不可。
     *
     * <p>单独一个判断，是为了让「结算」在能力缺失时**优雅降级**（转人工）而不是抛异常：
     * 订单已完成是事实，不能因为转账配置缺失就把确认收货回滚。
     */
    public boolean transferEnabled() {
        return enabled() && transferSceneId != null && !transferSceneId.isBlank();
    }

    /**
     * JSAPI 下单并生成小程序 {@code wx.requestPayment} 所需参数。
     *
     * <p>{@code out_trade_no} 直接用订单号：天然幂等，微信侧同一个单号重复下单只会刷新
     * {@code prepay_id}，不会产生两笔支付。
     *
     * @throws BizException {@code 3101}：微信侧失败（含网络、签名、参数错、openid 不匹配）
     */
    public PaySign prepay(String outTradeNo, String description, BigDecimal amountYuan,
                          String openid, LocalDateTime expireAt) {
        ensureReady();
        if (openid == null || openid.isBlank()) {
            // 历史用户缺 openid（早期 mock 登录建的号）时，微信会返回 400 且错误信息很含糊，
            // 不如本地先拦，日志里能一眼看出是「这个用户没有 openid」而不是「支付挂了」
            throw new BizException(ErrorCode.PREPAY_FAILED, "当前账号缺少微信标识，请重新进入小程序后再试");
        }
        PrepayRequest request = new PrepayRequest();
        request.setAppid(appId);
        request.setMchid(mchId);
        request.setDescription(truncate(description, 127));
        request.setOutTradeNo(outTradeNo);
        request.setTimeExpire(expireAt.atOffset(CN).format(RFC3339));
        request.setNotifyUrl(payNotifyUrl);
        Amount amount = new Amount();
        amount.setTotal(toFen(amountYuan));
        amount.setCurrency("CNY");
        request.setAmount(amount);
        Payer payer = new Payer();
        payer.setOpenid(openid);
        request.setPayer(payer);

        try {
            PrepayWithRequestPaymentResponse response = jsapi.prepayWithRequestPayment(request);
            return new PaySign(response.getTimeStamp(), response.getNonceStr(),
                    response.getPackageVal(), response.getSignType(), response.getPaySign());
        } catch (ServiceException e) {
            // 微信的业务错误要原样进日志（含 code/message），但不给用户看：
            // 里面会带 mchid、appid、甚至 openid 片段
            log.error("预支付失败 outTradeNo={} http={} code={} msg={}",
                    outTradeNo, e.getHttpStatusCode(), e.getErrorCode(), e.getErrorMessage());
            throw new BizException(ErrorCode.PREPAY_FAILED, "唤起支付失败，请重试", e);
        } catch (RuntimeException e) {
            log.error("预支付异常 outTradeNo={}", outTradeNo, e);
            throw new BizException(ErrorCode.PREPAY_FAILED, "唤起支付失败，请重试", e);
        }
    }

    /**
     * 查单。用于「回调丢失」的补偿（O04）。
     *
     * @return 查到的状态；{@code NOTPAY} / {@code CLOSED} 都是正常结果，不抛异常
     * @throws BizException {@code 3101}：网络或验签失败
     */
    public PayQuery query(String outTradeNo) {
        ensureReady();
        QueryOrderByOutTradeNoRequest request = new QueryOrderByOutTradeNoRequest();
        request.setMchid(mchId);
        request.setOutTradeNo(outTradeNo);
        try {
            Transaction tx = jsapi.queryOrderByOutTradeNo(request);
            String state = tx.getTradeState() == null ? "UNKNOWN" : tx.getTradeState().name();
            int totalFen = tx.getAmount() == null || tx.getAmount().getTotal() == null
                    ? -1 : tx.getAmount().getTotal();
            return new PayQuery(state, tx.getTransactionId(), totalFen, parseSuccessTime(tx.getSuccessTime()));
        } catch (ServiceException e) {
            log.error("查单失败 outTradeNo={} http={} code={} msg={}",
                    outTradeNo, e.getHttpStatusCode(), e.getErrorCode(), e.getErrorMessage());
            throw new BizException(ErrorCode.PREPAY_FAILED, "支付结果查询失败，请稍后在订单列表查看", e);
        } catch (RuntimeException e) {
            log.error("查单异常 outTradeNo={}", outTradeNo, e);
            throw new BizException(ErrorCode.PREPAY_FAILED, "支付结果查询失败，请稍后在订单列表查看", e);
        }
    }

    /**
     * 关单。**失败只记日志不抛**：调用点都是「订单已经取消/超时」的场景，
     * 微信侧关单失败最坏结果是用户还能对着一张废单付款——
     * 那种情况回调里金额校验与状态 CAS 会拒绝，且可以人工退款；
     * 但若因为关单失败把已经取消的订单回滚，用户会看到「取消成功又变回待支付」，体验更糟。
     */
    public void closeQuietly(String outTradeNo) {
        if (!enabled()) {
            return;
        }
        CloseOrderRequest request = new CloseOrderRequest();
        request.setMchid(mchId);
        request.setOutTradeNo(outTradeNo);
        try {
            jsapi.closeOrder(request);
        } catch (ServiceException e) {
            log.warn("关单失败（忽略） outTradeNo={} http={} code={} msg={}",
                    outTradeNo, e.getHttpStatusCode(), e.getErrorCode(), e.getErrorMessage());
        } catch (RuntimeException e) {
            log.warn("关单异常（忽略） outTradeNo={}", outTradeNo, e);
        }
    }

    /**
     * 发起退款（全额）。{@code POST /v3/refund/domestic/refunds}。
     *
     * <p>退款是真实出钱的动作，所以与转账一样：<b>重试复用同一个 {@code out_refund_no}</b>，
     * 由微信侧幂等，绝不能失败一次就换单号（会重复退钱）。
     *
     * @param amountYuan 退款金额（元）；本项目全额退款，恒等于订单成交价
     * @return 微信退款单号（{@code refund_id}），退款是异步的，到账以回调为准
     * @throws BizException {@code 3204}：微信侧失败（网络/签名/余额不足/参数错）
     */
    public String refund(String outTradeNo, String outRefundNo, BigDecimal amountYuan, String reason) {
        ensureReady();
        CreateRequest request = new CreateRequest();
        request.setOutTradeNo(outTradeNo);
        request.setOutRefundNo(outRefundNo);
        request.setReason(truncate(reason, 80));
        request.setNotifyUrl(refundNotifyUrl);
        AmountReq amount = new AmountReq();
        amount.setRefund((long) toFen(amountYuan));
        amount.setTotal((long) toFen(amountYuan));
        amount.setCurrency("CNY");
        request.setAmount(amount);
        try {
            com.wechat.pay.java.service.refund.model.Refund response = refundService.create(request);
            log.info("发起退款 outTradeNo={} outRefundNo={} refundId={} amount={}",
                    outTradeNo, outRefundNo, response.getRefundId(), amountYuan);
            return response.getRefundId();
        } catch (ServiceException e) {
            log.error("退款发起失败 outTradeNo={} http={} code={} msg={}",
                    outTradeNo, e.getHttpStatusCode(), e.getErrorCode(), e.getErrorMessage());
            throw new BizException(ErrorCode.REFUND_WX_FAILED,
                    "退款发起失败：" + e.getErrorCode(), e.getErrorCode(), e);
        } catch (RuntimeException e) {
            log.error("退款发起异常 outTradeNo={}", outTradeNo, e);
            throw new BizException(ErrorCode.REFUND_WX_FAILED, "退款发起失败", "NETWORK", e);
        }
    }

    /**
     * 查询退款单（{@code GET .../refunds/out-refund-no/{outRefundNo}}）。
     *
     * <p>用于回调丢失后的补偿与客服排查。与转账查单一样，超过微信保留期会查不到。
     */
    public RefundQuery queryRefund(String outRefundNo) {
        ensureReady();
        QueryByOutRefundNoRequest request = new QueryByOutRefundNoRequest();
        request.setOutRefundNo(outRefundNo);
        try {
            com.wechat.pay.java.service.refund.model.Refund response = refundService.queryByOutRefundNo(request);
            String state = response.getStatus() == null ? "UNKNOWN" : response.getStatus().name();
            return new RefundQuery(state, response.getRefundId(), response.getSuccessTime());
        } catch (ServiceException e) {
            log.error("退款查单失败 outRefundNo={} http={} code={} msg={}",
                    outRefundNo, e.getHttpStatusCode(), e.getErrorCode(), e.getErrorMessage());
            throw new BizException(ErrorCode.REFUND_WX_FAILED, "退款结果查询失败", e.getErrorCode(), e);
        } catch (RuntimeException e) {
            log.error("退款查单异常 outRefundNo={}", outRefundNo, e);
            throw new BizException(ErrorCode.REFUND_WX_FAILED, "退款结果查询失败", "NETWORK", e);
        }
    }

    /**
     * 解析退款回调：验签 → 解密 → 内部结构。
     *
     * <p>与支付回调一致，只翻译微信说了什么，不改状态。金额核对与 CAS 在退款 Service。
     */
    public RefundNotify parseRefundNotify(String serial, String nonce, String signature,
                                          String signType, String timestamp, String body) {
        ensureReady();
        RequestParam param = new RequestParam.Builder()
                .serialNumber(serial)
                .nonce(nonce)
                .signature(signature)
                .signType(signType == null || signType.isBlank() ? "WECHATPAY2-SHA256-RSA2048" : signType)
                .timestamp(timestamp)
                .body(body)
                .build();
        try {
            RefundNotification notification = notifyParser.parse(param, RefundNotification.class);
            String state = notification.getRefundStatus() == null
                    ? "UNKNOWN" : notification.getRefundStatus().name();
            int refundFen = notification.getAmount() == null || notification.getAmount().getRefund() == null
                    ? -1 : notification.getAmount().getRefund().intValue();
            return new RefundNotify(notification.getOutRefundNo(), notification.getOutTradeNo(),
                    notification.getRefundId(), state, refundFen, notification.getSuccessTime());
        } catch (ValidationException e) {
            log.error("退款回调验签失败 serial={} body={}", serial, body, e);
            throw new BizException(ErrorCode.PAY_NOTIFY_INVALID, "退款回调验签失败", e);
        } catch (RuntimeException e) {
            log.error("退款回调解析失败 serial={} body={}", serial, body, e);
            throw new BizException(ErrorCode.PAY_NOTIFY_INVALID, "退款回调解析失败", e);
        }
    }

    /**
     * 解析支付回调：验签 → 解密 → 转成内部结构。
     *
     * <p>返回前**不做任何业务判断**，只把「微信说了什么」翻译出来；
     * 金额核对、状态 CAS 在 {@link PayService}。这样验签失败与业务失败能分别观测。
     *
     * @throws BizException {@code 3103}：验签或解密失败（不返回给用户，只进日志）
     */
    public PayNotify parseNotify(String serial, String nonce, String signature,
                                String signType, String timestamp, String body) {
        ensureReady();
        RequestParam param = new RequestParam.Builder()
                .serialNumber(serial)
                .nonce(nonce)
                .signature(signature)
                .signType(signType == null || signType.isBlank() ? "WECHATPAY2-SHA256-RSA2048" : signType)
                .timestamp(timestamp)
                .body(body)
                .build();
        try {
            Transaction tx = notifyParser.parse(param, Transaction.class);
            String state = tx.getTradeState() == null ? "UNKNOWN" : tx.getTradeState().name();
            int totalFen = tx.getAmount() == null || tx.getAmount().getTotal() == null
                    ? -1 : tx.getAmount().getTotal();
            return new PayNotify(tx.getOutTradeNo(), tx.getTransactionId(), state, totalFen,
                    tx.getMchid(), tx.getAppid(), parseSuccessTime(tx.getSuccessTime()));
        } catch (ValidationException e) {
            log.error("回调验签失败 serial={} body={}", serial, body, e);
            throw new BizException(ErrorCode.PAY_NOTIFY_INVALID, "验签失败", e);
        } catch (RuntimeException e) {
            log.error("回调解析失败 serial={} body={}", serial, body, e);
            throw new BizException(ErrorCode.PAY_NOTIFY_INVALID, "回调解析失败", e);
        }
    }

    // ---------------------------------------------------------------- 商家转账

    /**
     * 发起转账（需收款人在微信里确认收款）。
     *
     * <p>{@code POST /v3/fund-app/mch-transfer/transfer-bills}，返回
     * {@code state=WAIT_USER_CONFIRM} + {@code package_info}，由小程序
     * {@code wx.requestMerchantTransfer({package})} 拉起确认页。
     *
     * <p><b>不要在这里判断「失败就换单重发」</b>：微信明确要求，HTTP 非 200 时不得立即换单号重试，
     * 否则有重复转账风险。重试一律用**同一个</b> {@code out_bill_no}，由微信侧幂等。
     *
     * @param amountYuan 元；调用方保证 ≥ 0.10（微信单笔下限）
     * @throws BizException {@code 3303}，{@code payload} 带微信错误码供调用方判断是否可重试
     */
    public TransferBill createTransfer(String outBillNo, String openid, BigDecimal amountYuan, String remark) {
        ensureTransferReady();
        if (openid == null || openid.isBlank()) {
            throw new BizException(ErrorCode.SETTLE_TRANSFER_FAILED, "收款人缺少微信标识", "NO_OPENID", null);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("appid", appId);
        body.put("out_bill_no", outBillNo);
        body.put("transfer_scene_id", transferSceneId);
        body.put("openid", openid);
        body.put("transfer_amount", toFen(amountYuan));
        body.put("transfer_remark", truncate(remark, 32));
        if (transferNotifyUrl != null && !transferNotifyUrl.isBlank()) {
            body.put("notify_url", transferNotifyUrl);
        }
        // 报备信息：微信要求「按场景准确填写」，info_type 是场景下的固定值，不是任意文案，
        // 所以它只能配置（运营去商户后台看清该场景要哪几个字段），代码不猜。
        // 1005 佣金报酬需要两组（岗位类型 / 报酬说明），故这里支持多组配置。
        List<Map<String, String>> infos = reportInfos();
        if (!infos.isEmpty()) {
            body.put("transfer_scene_report_infos", infos);
        }
        String json = writeJson(body);
        TransferBillResponse response = call(HttpMethod.POST,
                apiBaseUrl + "/v3/fund-app/mch-transfer/transfer-bills", json, TransferBillResponse.class);
        log.info("发起转账 outBillNo={} state={} transferBillNo={} amount={}",
                outBillNo, response.state, response.transfer_bill_no, amountYuan);
        return response.toBill();
    }

    // ---------------------------------------------------------------- 免确认收款授权

    /**
     * 发起免确认收款授权（{@code POST /v3/fund-app/mch-transfer/user-confirm-authorization}）。
     *
     * <p>返回的 {@code package_info} 由小程序 {@code wx.requestMerchantTransfer} 拉起授权页；
     * 用户同意后微信再回调 {@code authorization_notify_url}。
     *
     * @throws BizException {@code 3401}：缺 openid / 未配置回调 / 微信侧报错
     */
    public TransferAuth createTransferAuthorization(String outAuthorizationNo, String openid, String userDisplayName) {
        ensureTransferReady();
        if (transferAuthNotifyUrl == null || transferAuthNotifyUrl.isBlank()) {
            throw new BizException(ErrorCode.TRANSFER_AUTH_FAILED, "未配置授权回调地址", "NOT_CONFIGURED", null);
        }
        if (openid == null || openid.isBlank()) {
            throw new BizException(ErrorCode.TRANSFER_AUTH_FAILED, "当前账号缺少微信标识，请重新进入小程序", "NO_OPENID", null);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("out_authorization_no", outAuthorizationNo);
        body.put("appid", appId);
        body.put("openid", openid);
        body.put("transfer_scene_id", transferSceneId);
        body.put("user_display_name",
                userDisplayName == null || userDisplayName.isBlank() ? "校园用户" : truncate(userDisplayName, 32));
        body.put("authorization_notify_url", transferAuthNotifyUrl);

        TransferAuthResponse response = authCall(HttpMethod.POST,
                apiBaseUrl + "/v3/fund-app/mch-transfer/user-confirm-authorization",
                writeJson(body), TransferAuthResponse.class);
        log.info("发起收款授权 outAuthorizationNo={} state={} hasPackage={}",
                outAuthorizationNo, response.state, response.package_info != null);
        return response.toAuth();
    }

    /**
     * 主动查询授权状态（回调丢失时的兜底）。
     * {@code GET /v3/fund-app/mch-transfer/user-confirm-authorization/out-authorization-no/{no}}
     */
    public TransferAuth queryTransferAuthorization(String outAuthorizationNo) {
        ensureTransferReady();
        TransferAuthResponse response = authCall(HttpMethod.GET,
                apiBaseUrl + "/v3/fund-app/mch-transfer/user-confirm-authorization/out-authorization-no/"
                        + outAuthorizationNo,
                null, TransferAuthResponse.class);
        return response.toAuth();
    }

    /**
     * 免确认转账（{@code POST /v3/fund-app/mch-transfer/transfer-bills/transfer}）。
     *
     * <p>与需确认转账共用 {@code out_bill_no} 幂等规则：失败重试必须复用原单号。
     *
     * @param authorizationId 授权成功后拿到的 {@code authorization_id}
     */
    public TransferBill createTransferBillWithAuth(String outBillNo, String authorizationId,
                                                   BigDecimal amountYuan, String remark) {
        ensureTransferReady();
        if (authorizationId == null || authorizationId.isBlank()) {
            throw new BizException(ErrorCode.SETTLE_TRANSFER_FAILED, "缺少收款授权ID", "NO_AUTHORIZATION", null);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("appid", appId);
        body.put("out_bill_no", outBillNo);
        body.put("authorization_id", authorizationId);
        body.put("transfer_scene_id", transferSceneId);
        body.put("transfer_amount", toFen(amountYuan));
        body.put("transfer_remark", truncate(remark, 32));
        if (transferNotifyUrl != null && !transferNotifyUrl.isBlank()) {
            body.put("notify_url", transferNotifyUrl);
        }
        List<Map<String, String>> infos = reportInfos();
        if (!infos.isEmpty()) {
            body.put("transfer_scene_report_infos", infos);
        }
        TransferBillResponse response = call(HttpMethod.POST,
                apiBaseUrl + "/v3/fund-app/mch-transfer/transfer-bills/transfer",
                writeJson(body), TransferBillResponse.class);
        log.info("发起免确认转账 outBillNo={} state={} transferBillNo={}",
                outBillNo, response.state, response.transfer_bill_no);
        return response.toBill();
    }

    /**
     * 解析授权结果回调：验签 → 解密 → 内部结构，不改任何状态。
     *
     * <p>状态取值：{@code TAKING_EFFECT} 生效 / {@code CANCELLED} 用户取消 / {@code FAIL} 失败。
     */
    public TransferAuthNotify parseTransferAuthNotify(String serial, String nonce, String signature,
                                                      String signType, String timestamp, String body) {
        ensureReady();
        RequestParam param = new RequestParam.Builder()
                .serialNumber(serial)
                .nonce(nonce)
                .signature(signature)
                .signType(signType == null || signType.isBlank() ? "WECHATPAY2-SHA256-RSA2048" : signType)
                .timestamp(timestamp)
                .body(body)
                .build();
        try {
            TransferAuthNotifyResponse resource = notifyParser.parse(param, TransferAuthNotifyResponse.class);
            return new TransferAuthNotify(resource.out_authorization_no, resource.authorization_id,
                    resource.state, resource.fail_reason);
        } catch (ValidationException e) {
            log.error("授权回调验签失败 serial={} body={}", serial, body, e);
            throw new BizException(ErrorCode.PAY_NOTIFY_INVALID, "授权回调验签失败", e);
        } catch (RuntimeException e) {
            log.error("授权回调解析失败 serial={} body={}", serial, body, e);
            throw new BizException(ErrorCode.PAY_NOTIFY_INVALID, "授权回调解析失败", e);
        }
    }

    /**
     * 支付/退款回调的商户身份校验：报文的 mchid/appid 必须与本商户配置一致。
     *
     * <p>配置为空时不做校验（本地未开通支付的场景），否则严格比对。
     */
    public boolean matchesMerchant(String notifyMchId, String notifyAppId) {
        boolean mchOk = mchId == null || mchId.isBlank() || mchId.equals(notifyMchId);
        boolean appOk = appId == null || appId.isBlank() || appId.equals(notifyAppId);
        return mchOk && appOk;
    }

    /**
     * 查询转账单（{@code GET .../out-bill-no/{outBillNo}}）。
     *
     * <p>用途有两个：ST03 用户从确认页回来后的主动同步；以及回调丢失时的兜底。
     * 微信只保留最近 30 天的单子可查——超过 30 天只能靠资金账单对账，这点必须知道，
     * 否则「查不到」会被误判成「单子不存在」。
     */
    public TransferBill queryTransfer(String outBillNo) {
        ensureTransferReady();
        TransferBillResponse response = call(HttpMethod.GET,
                apiBaseUrl + "/v3/fund-app/mch-transfer/transfer-bills/out-bill-no/" + outBillNo,
                null, TransferBillResponse.class);
        return response.toBill();
    }

    /**
     * 解析商家转账回调：验签 → 解密 → 内部结构。
     *
     * <p>和支付回调一样，这里**只翻译微信说了什么**，不改任何状态。
     */
    public TransferNotify parseTransferNotify(String serial, String nonce, String signature,
                                              String signType, String timestamp, String body) {
        ensureReady();
        RequestParam param = new RequestParam.Builder()
                .serialNumber(serial)
                .nonce(nonce)
                .signature(signature)
                .signType(signType == null || signType.isBlank() ? "WECHATPAY2-SHA256-RSA2048" : signType)
                .timestamp(timestamp)
                .body(body)
                .build();
        try {
            TransferNotifyResponse resource = notifyParser.parse(param, TransferNotifyResponse.class);
            return new TransferNotify(resource.out_bill_no, resource.transfer_bill_no,
                    resource.state, resource.fail_reason, resource.transfer_amount);
        } catch (ValidationException e) {
            log.error("转账回调验签失败 serial={} body={}", serial, body, e);
            throw new BizException(ErrorCode.PAY_NOTIFY_INVALID, "转账回调验签失败", e);
        } catch (RuntimeException e) {
            log.error("转账回调解析失败 serial={} body={}", serial, body, e);
            throw new BizException(ErrorCode.PAY_NOTIFY_INVALID, "转账回调解析失败", e);
        }
    }

    // ---------------------------------------------------------------- 内部

    private void ensureReady() {
        if (!enabled()) {
            throw new BizException(ErrorCode.PREPAY_FAILED, "支付功能暂未开通");
        }
    }

    private void ensureTransferReady() {
        if (!transferEnabled()) {
            throw new BizException(ErrorCode.SETTLE_TRANSFER_FAILED, "商家转账未开通", "NOT_ENABLED", null);
        }
    }

    /**
     * 通用请求。签名、应答验签、超时都由 SDK 的 {@code HttpClient} 负责，这里只负责
     * 「拼报文 → 抛业务异常 → 反序列化」。
     *
     * <p>微信的错误码放进 {@code payload}（{@code REFUND...}/{@code NOT_ENOUGH} 等）：
     * 调用方要按错误码决定「等会儿用同一单号重试」还是「直接转人工」，
     * 只给一句中文文案是判断不了的。
     */
    private <T> T call(HttpMethod method, String url, String body, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.addHeader(Constant.ACCEPT, MediaType.APPLICATION_JSON.getValue());
        HttpRequest.Builder builder = new HttpRequest.Builder()
                .httpMethod(method)
                .url(url)
                .headers(headers);
        if (body != null) {
            headers.addHeader(Constant.CONTENT_TYPE, MediaType.APPLICATION_JSON.getValue());
            builder.body(new JsonRequestBody.Builder().body(body).build());
        }
        try {
            return httpClient.execute(builder.build(), type).getServiceResponse();
        } catch (ServiceException e) {
            log.error("转账接口失败 url={} http={} code={} msg={}",
                    url, e.getHttpStatusCode(), e.getErrorCode(), e.getErrorMessage());
            throw new BizException(ErrorCode.SETTLE_TRANSFER_FAILED,
                    "转账接口失败：" + e.getErrorCode(), e.getErrorCode(), e);
        } catch (RuntimeException e) {
            log.error("转账接口异常 url={}", url, e);
            throw new BizException(ErrorCode.SETTLE_TRANSFER_FAILED, "转账接口异常", "NETWORK", e);
        }
    }

    /**
     * 解析场景报备信息。空配置返回空列表（部分场景微信不要求报备）。
     *
     * <p>配置格式：{@code 信息类型=信息内容;信息类型=信息内容}（中文分号也兼容）。
     * 1005 佣金报酬必须两组：岗位类型 / 报酬说明。
     */
    private List<Map<String, String>> reportInfos() {
        List<Map<String, String>> infos = new ArrayList<>(2);
        String configured = transferSceneReportInfos == null ? "" : transferSceneReportInfos.trim();
        if (!configured.isEmpty()) {
            for (String item : configured.replace('；', ';').split(";")) {
                String value = item.trim();
                if (value.isEmpty()) {
                    continue;
                }
                String[] pair = value.contains("=") ? value.split("=", 2) : value.split(":", 2);
                if (pair.length != 2 || pair[0].isBlank() || pair[1].isBlank()) {
                    throw new IllegalStateException(
                            "cm.pay.transfer-scene-report-infos 格式错误，应为：信息类型=信息内容;信息类型=信息内容");
                }
                infos.add(reportInfo(pair[0].trim(), pair[1].trim()));
            }
        } else if (transferSceneInfoType != null && !transferSceneInfoType.isBlank()) {
            // 兼容旧配置：只配一组时报备一组
            infos.add(reportInfo(transferSceneInfoType.trim(), transferSceneInfoContent));
        }
        return infos;
    }

    private static Map<String, String> reportInfo(String type, String content) {
        Map<String, String> info = new LinkedHashMap<>();
        info.put("info_type", type);
        info.put("info_content", truncate(content, 32));
        return info;
    }

    /** 授权接口专用请求：错误码统一映射为 3401，便于前端提示「去授权」 */
    private <T> T authCall(HttpMethod method, String url, String body, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.addHeader(Constant.ACCEPT, MediaType.APPLICATION_JSON.getValue());
        HttpRequest.Builder builder = new HttpRequest.Builder()
                .httpMethod(method)
                .url(url)
                .headers(headers);
        if (body != null) {
            headers.addHeader(Constant.CONTENT_TYPE, MediaType.APPLICATION_JSON.getValue());
            builder.body(new JsonRequestBody.Builder().body(body).build());
        }
        try {
            return httpClient.execute(builder.build(), type).getServiceResponse();
        } catch (ServiceException e) {
            log.error("授权接口失败 url={} http={} code={} msg={}",
                    url, e.getHttpStatusCode(), e.getErrorCode(), e.getErrorMessage());
            throw new BizException(ErrorCode.TRANSFER_AUTH_FAILED,
                    "授权接口失败：" + e.getErrorCode(), e.getErrorCode(), e);
        } catch (RuntimeException e) {
            log.error("授权接口异常 url={}", url, e);
            throw new BizException(ErrorCode.TRANSFER_AUTH_FAILED, "授权接口异常", "NETWORK", e);
        }
    }

    private static String writeJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            // 这里的对象全是 Map/List/String/Integer，序列化不可能失败；真失败说明代码写错了
            throw new IllegalStateException("转账报文序列化失败", e);
        }
    }

    private static void require(String key, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("cm.pay.enabled=true 但缺少配置 " + key
                    + "：支付相关配置必须在部署时配齐，否则用户点支付会无反应");
        }
    }

    /** 元 → 分。统一走 {@code MoneyUtil}，避免两个类各算一遍导致口径不一致 */
    private static int toFen(BigDecimal yuan) {
        try {
            return com.campusmarket.common.money.MoneyUtil.toFen(yuan);
        } catch (ArithmeticException e) {
            throw new BizException(ErrorCode.PREPAY_FAILED, "支付金额精度异常");
        }
    }

    /** 微信 {@code success_time} 是 RFC3339（{@code 2026-10-25T20:33:10+08:00}），可能为 null（未支付） */
    private static LocalDateTime parseSuccessTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.ofInstant(
                    java.time.OffsetDateTime.parse(value).toInstant(), java.time.ZoneId.of("Asia/Shanghai"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    /**
     * 小程序 {@code wx.requestPayment} 的五个参数，原样透传。
     *
     * <p>字段名是微信规定的（{@code package} 是 Java 关键字，所以属性叫 {@code packageVal}，
     * 序列化时由 {@link com.campusmarket.app.module.trade.pay.PayVO.PayParams} 映射成 {@code package}）。
     */
    public record PaySign(String timeStamp, String nonceStr, String packageVal,
                          String signType, String paySign) {
    }

    /**
     * @param tradeState   微信交易状态：SUCCESS / REFUND / NOTPAY / CLOSED / REVOKED / USERPAYING / PAYERROR
     * @param totalFen     微信侧金额（分）；{@code -1} 表示报文里没有金额，调用方必须按「校验失败」处理
     * @param successTime  支付成功时间，未支付为 null
     */
    public record PayQuery(String tradeState, String transactionId, int totalFen, LocalDateTime successTime) {

        public boolean isSuccess() {
            return "SUCCESS".equals(tradeState);
        }
    }

    /** 回调报文解密后的业务字段，全部来自微信原文 */
    public record PayNotify(String outTradeNo, String transactionId, String tradeState, int totalFen,
                            String mchId, String appId, LocalDateTime successTime) {

        public boolean isSuccess() {
            return "SUCCESS".equals(tradeState);
        }
    }

    /**
     * 退款查单结果。
     *
     * @param state      微信退款状态：SUCCESS / CLOSED / PROCESSING / ABNORMAL
     * @param refundId   微信退款单号
     * @param successTime 退款成功时间（RFC3339 字符串，可能为 null）
     */
    public record RefundQuery(String state, String refundId, String successTime) {

        public boolean isSuccess() {
            return "SUCCESS".equals(state);
        }
    }

    /**
     * 退款回调解密后的字段。
     *
     * @param refundFen 微信侧退款金额（分）；{@code -1} 表示报文里没有金额
     */
    public record RefundNotify(String outRefundNo, String outTradeNo, String refundId,
                               String state, int refundFen, String successTime) {

        public boolean isSuccess() {
            return "SUCCESS".equals(state);
        }
    }

    // ---------------------------------------------------------------- 转账数据结构

    /**
     * 转账单状态（微信 {@code state} 的全部取值）。
     *
     * <p>取值集合来自微信文档，不是我们的状态机：我们的 {@code ct_settlement.status} 是它的**映射结果**。
     * 两张状态表分开，是因为微信随时可能加状态，加了之后应该是「映射表多一个分支」，
     * 而不是「库表多一个码值 + 前端多一个 tab」。
     */
    public enum TransferState {
        ACCEPTED, PROCESSING, WAIT_USER_CONFIRM, TRANSFERING, SUCCESS, FAIL, CANCELING, CANCELLED, UNKNOWN;

        public static TransferState of(String raw) {
            if (raw == null || raw.isBlank()) {
                return UNKNOWN;
            }
            try {
                return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return UNKNOWN;
            }
        }

        /** 终态：不会自己再变了，可以停止轮询 */
        public boolean isTerminal() {
            return this == SUCCESS || this == FAIL || this == CANCELLED;
        }
    }

    /**
     * @param amountFen  转账金额（分）；{@code -1} 表示报文里没有该字段
     * @param packageInfo 拉起收款确认页的 package（仅 WAIT_USER_CONFIRM 有值，24h 内有效）
     */
    public record TransferBill(String outBillNo, String transferBillNo, TransferState state,
                               String packageInfo, String failReason, int amountFen) {
    }

    /** 转账回调解密后的字段 */
    public record TransferNotify(String outBillNo, String transferBillNo, String state,
                                 String failReason, int amountFen) {

        public TransferState stateEnum() {
            return TransferState.of(state);
        }
    }

    /** 收款授权结果（申请与查询共用） */
    public record TransferAuth(String outAuthorizationNo, String packageInfo,
                               String authorizationId, String state) {

        public boolean takingEffect() {
            return "TAKING_EFFECT".equalsIgnoreCase(state == null ? "" : state.trim());
        }
    }

    /** 授权回调解密后的字段 */
    public record TransferAuthNotify(String outAuthorizationNo, String authorizationId,
                                     String state, String failReason) {

        public boolean takingEffect() {
            return "TAKING_EFFECT".equalsIgnoreCase(state == null ? "" : state.trim());
        }
    }

    /** 授权接口应答：字段名必须与微信 JSON 完全一致（下划线），否则 Gson 静默解析为 null */
    static final class TransferAuthResponse {
        String out_authorization_no;
        String package_info;
        String authorization_id;
        String state;
        String fail_reason;

        TransferAuth toAuth() {
            return new TransferAuth(out_authorization_no, package_info, authorization_id, state);
        }
    }

    /** 授权回调 resource 解密后的报文 */
    static final class TransferAuthNotifyResponse {
        String out_authorization_no;
        String authorization_id;
        String state;
        String fail_reason;
    }

    /**
     * 转账接口应答。
     *
     * <p><b>字段名必须与微信 JSON 完全一致（下划线）</b>：SDK 内部用 Gson 且未开字段名策略，
     * 写成驼峰会被静默解析成 null——「HTTP 200 但 state 为 null」是最难查的一类问题。
     * 访问权限是包内（默认），Gson 靠反射直接写字段，不需要 setter。
     */
    static final class TransferBillResponse {
        String out_bill_no;
        String transfer_bill_no;
        String state;
        String package_info;
        String fail_reason;
        Integer transfer_amount;
        String create_time;
        String update_time;

        TransferBill toBill() {
            return new TransferBill(out_bill_no, transfer_bill_no, TransferState.of(state),
                    package_info, fail_reason, transfer_amount == null ? -1 : transfer_amount);
        }
    }

    /** 转账回调 {@code resource} 解密后的报文，同样用下划线字段名 */
    static final class TransferNotifyResponse {
        String out_bill_no;
        String transfer_bill_no;
        String state;
        String fail_reason;
        Integer transfer_amount;
    }
}
