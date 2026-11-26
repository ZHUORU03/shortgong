package com.campusmarket.app.module.trade.settle;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 我的收入（ST01~ST03）。
 *
 * <p>路由顺序：{@code /settlements/summary} 必须写在 {@code /settlements/{billNo}/sync} 前面
 * 才好读（Spring 会字面优先，但读代码的人不会记得这条规则）。
 */
@Tag(name = "结算", description = "我的收入：结算单列表、收入汇总、确认收款后同步")
@RestController
@RequestMapping("/settlements")
public class SettlementController {

    private final SettlementService settlementService;

    public SettlementController(SettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @Operation(summary = "结算单列表",
            description = "待确认收款（WAIT_CONFIRM）置顶，其余按时间倒序；packageInfo 仅该状态有值")
    @GetMapping
    public Result<SettlementVO.Page> list(@CurrentUser AuthPrincipal principal,
                                          @Parameter(description = "WAIT_TRANSFER/TRANSFERING/WAIT_CONFIRM/ARRIVED/RETRYING/MANUAL/EXPIRED")
                                          @RequestParam(value = "status", required = false) String status,
                                          @RequestParam(value = "cursor", required = false) String cursor,
                                          @RequestParam(value = "limit", required = false) Integer limit) {
        return Result.ok(settlementService.list(principal.uid(), status, cursor, limit));
    }

    @Operation(summary = "收入汇总",
            description = "totalArrived 只算已到账；pendingAmount 算在途（不含转人工/已过期）")
    @GetMapping("/summary")
    public Result<SettlementVO.Summary> summary(@CurrentUser AuthPrincipal principal) {
        return Result.ok(settlementService.summary(principal.uid()));
    }

    @Operation(summary = "确认收款后同步",
            description = "用户在微信确认收款后调用；未到账返回 3302，前端保持「处理中」不弹错误")
    @PostMapping("/{billNo}/sync")
    public Result<SettlementVO.Sync> sync(@CurrentUser AuthPrincipal principal,
                                          @PathVariable String billNo) {
        return Result.ok(settlementService.sync(principal.uid(), billNo));
    }
}
