package com.campusmarket.app.module.trade.auth;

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
 * 收款授权结果回调（微信 → 商户）。
 *
 * <p>与支付/转账回调一致：响应体必须是微信规定的裸 {@code {"code":"SUCCESS"}}；
 * 本地暂时找不到授权记录时返回 500，让微信重推。
 */
@Tag(name = "收款授权回调", description = "微信免确认收款授权结果通知（免鉴权，公钥验签）")
@RestController
@RequestMapping("/payment")
public class TransferAuthNotifyController {

    private static final Logger log = LoggerFactory.getLogger(TransferAuthNotifyController.class);

    private final TransferAuthService transferAuthService;

    public TransferAuthNotifyController(TransferAuthService transferAuthService) {
        this.transferAuthService = transferAuthService;
    }

    @PublicApi
    @Operation(summary = "收款授权结果回调",
            description = "验签 → 解密 → 按 out_authorization_no 更新钱包授权状态")
    @PostMapping("/transfer-auth/notify")
    public ResponseEntity<Map<String, String>> notify(HttpServletRequest request,
                                                      @RequestBody(required = false) String body) {
        String serial = request.getHeader("Wechatpay-Serial");
        String nonce = request.getHeader("Wechatpay-Nonce");
        String signature = request.getHeader("Wechatpay-Signature");
        String signType = request.getHeader("Wechatpay-Signature-Type");
        String timestamp = request.getHeader("Wechatpay-Timestamp");

        if (body == null || body.isBlank() || signature == null || nonce == null || timestamp == null) {
            log.warn("授权回调报文不完整 path={} hasBody={} hasSig={}",
                    request.getRequestURI(), body != null, signature != null);
            return ResponseEntity.badRequest().body(fail("报文不完整"));
        }
        try {
            boolean retry = transferAuthService.handleNotify(serial, nonce, signature, signType, timestamp, body);
            if (retry) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("稍后重试"));
            }
            return ResponseEntity.ok(ok());
        } catch (BizException e) {
            log.error("授权回调处理失败 code={} msg={}", e.getErrorCode().getCode(), e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("处理失败"));
        } catch (RuntimeException e) {
            log.error("授权回调处理异常", e);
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
