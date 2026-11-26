package com.campusmarket.app.module.subscription;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订阅与提醒接口（M05~M09）。
 *
 * <p>全需登录。订阅是个人数据，不存在免鉴权场景。
 */
@Tag(name = "订阅与提醒", description = "订阅增删查、提醒设置、额度上报")
@RestController
@RequestMapping("/subscriptions")
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    public SubscriptionController(SubscriptionService subscriptionService) {
        this.subscriptionService = subscriptionService;
    }

    @Operation(summary = "订阅列表", description = "设置 + 关键词 + 分类 + 上限")
    @GetMapping
    public Result<SubscriptionVO.ListView> list(@CurrentUser AuthPrincipal principal) {
        return Result.ok(subscriptionService.list(principal.uid()));
    }

    @Operation(summary = "新增订阅", description = "KEYWORD/CATEGORY；重复返回既有行")
    @PostMapping
    public Result<SubscriptionVO.AddResult> add(@CurrentUser AuthPrincipal principal,
                                                @Valid @RequestBody SubscriptionRequest.Add request) {
        return Result.ok(subscriptionService.add(principal.uid(), principal.schoolId(), request));
    }

    @Operation(summary = "删除订阅")
    @DeleteMapping("/{id}")
    public Result<SubscriptionVO.DeleteResult> delete(@CurrentUser AuthPrincipal principal,
                                                      @PathVariable Long id) {
        return Result.ok(subscriptionService.delete(principal.uid(), id));
    }

    @Operation(summary = "提醒设置（读）")
    @GetMapping("/settings")
    public Result<SubscriptionVO.Settings> settings(@CurrentUser AuthPrincipal principal) {
        return Result.ok(subscriptionService.settings(principal.uid()));
    }

    @Operation(summary = "提醒设置（写）", description = "总开关，落库 ct_user.alert_enabled")
    @PutMapping("/settings")
    public Result<SubscriptionVO.Settings> updateSettings(@CurrentUser AuthPrincipal principal,
                                                          @RequestBody SubscriptionRequest.UpdateSettings request) {
        return Result.ok(subscriptionService.updateSettings(principal.uid(), request));
    }

    @Operation(summary = "订阅额度上报", description = "一次性订阅授权成功后回报，remain_cnt+1")
    @PostMapping("/wx-quota")
    public Result<SubscriptionVO.QuotaResult> reportQuota(@CurrentUser AuthPrincipal principal,
                                                          @RequestBody SubscriptionRequest.ReportQuota request) {
        return Result.ok(subscriptionService.reportQuota(principal.uid(), request));
    }
}
