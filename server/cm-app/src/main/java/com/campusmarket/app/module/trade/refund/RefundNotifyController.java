package com.campusmarket.app.module.trade.refund;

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
 * 微信退款回调（PY02）。
 *
 * <p>与 {@code PaymentNotifyController} 同一套偏离约定：响应体是微信规定的
 * {@code {"code":"SUCCESS","message":"成功"}}，不是全站 {@code Result}。
 * 退款回调到达时钱已经在退回路上，处理失败必须让微信重推，不能假装成功。
 */
@Tag(name = "退款回调", description = "微信退款异步通知（免鉴权，公钥验签）")
@RestController
@RequestMapping("/payment")
public class RefundNotifyController {

    private static final Logger log = LoggerFactory.getLogger(RefundNotifyController.class);

    private final RefundService refundService;

    public RefundNotifyController(RefundService refundService) {
        this.refundService = refundService;
    }

    @PublicApi
    @Operation(summary = "退款结果回调", description = "验签 → 解密 → 金额核对 → CAS 到账")
    @PostMapping("/refund/notify")
    public ResponseEntity<Map<String, String>> notify(HttpServletRequest request,
                                                      @RequestBody(required = false) String body) {
        String serial = request.getHeader("Wechatpay-Serial");
        String nonce = request.getHeader("Wechatpay-Nonce");
        String signature = request.getHeader("Wechatpay-Signature");
        String signType = request.getHeader("Wechatpay-Signature-Type");
        String timestamp = request.getHeader("Wechatpay-Timestamp");

        if (body == null || body.isBlank() || signature == null || nonce == null || timestamp == null) {
            log.warn("退款回调报文不完整 hasBody={} hasSig={}", body != null, signature != null);
            return ResponseEntity.badRequest().body(fail("报文不完整"));
        }

        try {
            boolean retry = refundService.handleNotify(serial, nonce, signature, signType, timestamp, body);
            if (retry) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("稍后重试"));
            }
            return ResponseEntity.ok(ok());
        } catch (BizException e) {
            log.error("退款回调处理失败 code={} msg={}", e.getErrorCode().getCode(), e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("处理失败"));
        } catch (RuntimeException e) {
            log.error("退款回调处理异常", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("系统繁忙"));
        }
    }

    private static Map<String, String> ok() {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("code", "SUCCESS");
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
