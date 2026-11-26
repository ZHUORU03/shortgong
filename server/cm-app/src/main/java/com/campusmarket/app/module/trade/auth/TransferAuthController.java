package com.campusmarket.app.module.trade.auth;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 免确认收款授权（TA01~TA03）。
 *
 * <p>授权是「卖家能不能直接收钱」的前置条件：发布闲置前强门槛，
 * 收入页也提供入口，避免成交后才发现钱转不出去。
 */
@Tag(name = "收款授权", description = "商家转账免确认收款授权：发起、查询、重置")
@RestController
@RequestMapping("/transfer-auth")
public class TransferAuthController {

    private final TransferAuthService transferAuthService;

    public TransferAuthController(TransferAuthService transferAuthService) {
        this.transferAuthService = transferAuthService;
    }

    @Operation(summary = "发起收款授权",
            description = "返回 packageInfo 供 wx.requestMerchantTransfer 拉起授权页；已授权返回 status=2")
    @PostMapping("/init")
    public Result<TransferAuthVO.Init> init(@CurrentUser AuthPrincipal principal) {
        return Result.ok(transferAuthService.init(principal.uid()));
    }

    @Operation(summary = "查询授权状态",
            description = "0 未授权 / 1 授权中 / 2 已授权；授权中会主动向微信刷新一次")
    @GetMapping("/status")
    public Result<TransferAuthVO.Status> status(@CurrentUser AuthPrincipal principal) {
        return Result.ok(transferAuthService.status(principal.uid()));
    }

    @Operation(summary = "重置授权中状态", description = "微信授权页被用户中断后，重新发起前调用")
    @PostMapping("/reset")
    public Result<TransferAuthVO.Reset> reset(@CurrentUser AuthPrincipal principal) {
        return Result.ok(transferAuthService.reset(principal.uid()));
    }
}
