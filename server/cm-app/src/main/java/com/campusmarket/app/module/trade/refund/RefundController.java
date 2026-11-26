package com.campusmarket.app.module.trade.refund;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 退款接口（R01~R05）。
 *
 * <p><b>权限判断全在 Service</b>：谁能申请、谁能同意、谁能撤回，都按 {@code uid}
 * 与订单买卖方、退款单买卖方比对，Controller 只取参数调 Service 包 Result。
 * 判断散在两层是越权漏洞的常见来源。
 */
@Tag(name = "退款", description = "申请、详情、同意、拒绝、撤回（仅全额退款）")
@RestController
public class RefundController {

    private final RefundService refundService;

    public RefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    @Operation(summary = "申请退款（仅买家）",
            description = "可退状态：待交付/待确认；同一订单同时仅一笔处理中退款")
    @PostMapping("/orders/{orderNo}/refunds")
    public Result<RefundVO.ApplyResult> apply(@CurrentUser AuthPrincipal principal,
                                              @PathVariable String orderNo,
                                              @Valid @RequestBody RefundRequest.Apply request) {
        return Result.ok(refundService.apply(principal.uid(), orderNo, request));
    }

    @Operation(summary = "退款详情（参与方）", description = "返回最近一笔退款单；无退款返回 data=null")
    @GetMapping("/orders/{orderNo}/refunds/latest")
    public Result<RefundVO.Detail> detail(@CurrentUser AuthPrincipal principal,
                                          @PathVariable String orderNo) {
        return Result.ok(refundService.detail(principal.uid(), orderNo));
    }

    @Operation(summary = "卖家同意退款（仅卖家）", description = "立即调微信退款，到账以回调为准")
    @PostMapping("/refunds/{refundNo}/agree")
    public Result<RefundVO.ActionResult> agree(@CurrentUser AuthPrincipal principal,
                                               @PathVariable String refundNo) {
        return Result.ok(refundService.agree(principal.uid(), refundNo));
    }

    @Operation(summary = "卖家拒绝退款（仅卖家）", description = "拒绝后转客服仲裁")
    @PostMapping("/refunds/{refundNo}/reject")
    public Result<RefundVO.ActionResult> reject(@CurrentUser AuthPrincipal principal,
                                                @PathVariable String refundNo,
                                                @Valid @RequestBody RefundRequest.Reject request) {
        return Result.ok(refundService.reject(principal.uid(), refundNo, request.rejectReason()));
    }

    @Operation(summary = "买家撤回退款（仅买家）", description = "仅待卖家处理/待仲裁可撤回")
    @PostMapping("/refunds/{refundNo}/withdraw")
    public Result<RefundVO.WithdrawResult> withdraw(@CurrentUser AuthPrincipal principal,
                                                    @PathVariable String refundNo) {
        return Result.ok(refundService.withdraw(principal.uid(), refundNo));
    }
}
