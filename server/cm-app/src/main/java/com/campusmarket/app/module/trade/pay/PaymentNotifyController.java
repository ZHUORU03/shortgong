package com.campusmarket.app.module.trade.pay;

import com.campusmarket.app.web.auth.PublicApi;
import com.campusmarket.common.exception.BizException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 微信支付回调（PY01）。
 *
 * <h3>这个接口必须偏离全站约定</h3>
 * 响应体**不是** {@code Result}，而是微信规定的 {@code {"code":"SUCCESS","message":"成功"}}。
 * 返回 {@code Result} 会被微信当成处理失败并重推——每天几千次重推，日志里全是「回调失败」。
 * 这是全项目唯一一处可以不走统一响应体的地方，改动前请先确认微信文档。
 *
 * <h3>为什么用 {@code @RequestBody String} 而不是解析成对象</h3>
 * 验签算的是**原始报文字节**的 SHA256，任何反序列化再序列化都会改变空白与字段顺序，
 * 导致「报文完全合法但验签失败」。必须把原始字符串原样交给 SDK，
 * 顺带也就有了 {@code raw_notify} 要存的原文。
 *
 * <p>本接口免鉴权（{@code @PublicApi}）：微信不带我们的 JWT，身份由平台签名证明。
 */
@Tag(name = "支付回调", description = "微信支付异步通知（免鉴权，公钥验签）")
@RestController
@RequestMapping("/payment")
public class PaymentNotifyController {

    private static final Logger log = LoggerFactory.getLogger(PaymentNotifyController.class);

    private static final String SUCCESS_BODY = "SUCCESS";

    private final PayService payService;

    public PaymentNotifyController(PayService payService) {
        this.payService = payService;
    }

    @PublicApi
    @Operation(summary = "支付结果回调",
            description = "验签 → 解密 → 金额核对 → CAS 改状态。重复回调返回成功，不重复处理")
    @PostMapping("/notify")
    public ResponseEntity<Map<String, String>> notify(HttpServletRequest request,
                                                      @RequestBody(required = false) String body) {
        String serial = request.getHeader("Wechatpay-Serial");
        String nonce = request.getHeader("Wechatpay-Nonce");
        String signature = request.getHeader("Wechatpay-Signature");
        String signType = request.getHeader("Wechatpay-Signature-Type");
        String timestamp = request.getHeader("Wechatpay-Timestamp");

        if (body == null || body.isBlank() || signature == null || nonce == null || timestamp == null) {
            // 缺字段说明不是微信发的（或是探测请求）。回 400 而不是 500：
            // 500 会让微信按「我方故障」重推，而这种请求重推一万次也不会变合法
            log.warn("回调报文不完整 path={} hasBody={} hasSig={}",
                    request.getRequestURI(), body != null, signature != null);
            return ResponseEntity.badRequest().body(fail("报文不完整"));
        }

        try {
            PayService.NotifyOutcome outcome =
                    payService.handleNotify(serial, nonce, signature, signType, timestamp, body);
            if (outcome == PayService.NotifyOutcome.RETRY) {
                // 数据未就绪（如订单尚未提交完）：让微信重推，这是它存在的意义
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("稍后重试"));
            }
            // OK 与 AMOUNT_MISMATCH 都回成功：后者已在业务层打 ERROR 告警，
            // 让微信重推 8 次也不可能把金额对上，只会拖慢后续真实通知
            return ResponseEntity.ok(ok());
        } catch (BizException e) {
            // 验签/解密失败（3103）：回 500 触发重推，同时这条日志必须能看到
            log.error("回调处理失败 code={} msg={}", e.getErrorCode().getCode(), e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("处理失败"));
        } catch (RuntimeException e) {
            log.error("回调处理异常", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("系统繁忙"));
        }
    }

    private static Map<String, String> ok() {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("code", SUCCESS_BODY);
        body.put("message", "成功");
        return body;
    }

    private static Map<String, String> fail(String message) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("code", "FAIL");
        body.put("message", message);
        return body;
    }
}
