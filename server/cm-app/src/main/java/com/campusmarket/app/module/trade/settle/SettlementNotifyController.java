package com.campusmarket.app.module.trade.settle;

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
 * 商家转账回调（ST04）。
 *
 * <p>和支付回调（PY01）一样，响应体必须是微信规定的 {@code {"code":"SUCCESS"}}，
 * 不能用 {@code Result}，否则微信会认为处理失败并持续重推。
 *
 * <p>路径是 {@code /settlement/notify}（单数）而不是 {@code /settlements/notify}：
 * 这是 openapi 契约里已经定下的，且它属于「通道回调」而不是「我的收入」的资源集合。
 */
@Tag(name = "结算回调", description = "微信商家转账异步通知（免鉴权，公钥验签）")
@RestController
@RequestMapping("/settlement")
public class SettlementNotifyController {

    private static final Logger log = LoggerFactory.getLogger(SettlementNotifyController.class);

    private final SettlementService settlementService;

    public SettlementNotifyController(SettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @PublicApi
    @Operation(summary = "商家转账结果回调",
            description = "验签 → 解密 → 金额核对 → CAS 到账。重复回调返回成功，不重复发通知")
    @PostMapping("/notify")
    public ResponseEntity<Map<String, String>> notify(HttpServletRequest request,
                                                      @RequestBody(required = false) String body) {
        String serial = request.getHeader("Wechatpay-Serial");
        String nonce = request.getHeader("Wechatpay-Nonce");
        String signature = request.getHeader("Wechatpay-Signature");
        String signType = request.getHeader("Wechatpay-Signature-Type");
        String timestamp = request.getHeader("Wechatpay-Timestamp");

        if (body == null || body.isBlank() || signature == null || nonce == null || timestamp == null) {
            log.warn("转账回调报文不完整 path={} hasBody={} hasSig={}",
                    request.getRequestURI(), body != null, signature != null);
            return ResponseEntity.badRequest().body(fail("报文不完整"));
        }
        try {
            boolean retry = settlementService.handleNotify(serial, nonce, signature, signType, timestamp, body);
            if (retry) {
                // 本地还没这张单（回调先于事务提交到达）：让微信重推是它存在的意义
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("稍后重试"));
            }
            return ResponseEntity.ok(ok());
        } catch (BizException e) {
            log.error("转账回调处理失败 code={} msg={}", e.getErrorCode().getCode(), e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(fail("处理失败"));
        } catch (RuntimeException e) {
            log.error("转账回调处理异常", e);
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
