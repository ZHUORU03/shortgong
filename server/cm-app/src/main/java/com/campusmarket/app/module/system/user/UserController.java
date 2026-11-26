package com.campusmarket.app.module.system.user;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.app.web.auth.TokenBlacklist;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户相关。**全部需要登录**（不标 {@code @PublicApi}）。
 *
 * <p>所有方法都从 {@code @CurrentUser} 取 uid，<b>不接受任何前端传入的用户 id</b>——
 * 这是「身份判定一律在服务端」的落地方式（接口说明书 §1.3）。
 */
@Tag(name = "user", description = "当前用户")
@RestController
@RequestMapping("/user")
public class UserController {

    private final UserService userService;
    private final TokenBlacklist tokenBlacklist;

    public UserController(UserService userService, TokenBlacklist tokenBlacklist) {
        this.userService = userService;
        this.tokenBlacklist = tokenBlacklist;
    }

    @Operation(summary = "当前用户详情")
    @GetMapping("/me")
    public Result<UserVO.Profile> me(@CurrentUser AuthPrincipal principal) {
        return Result.ok(userService.currentUser(principal.uid()));
    }

    @Operation(summary = "我的主页四格数据")
    @GetMapping("/overview")
    public Result<UserVO.Overview> overview(@CurrentUser AuthPrincipal principal) {
        return Result.ok(userService.overview(principal.uid()));
    }

    @Operation(summary = "更新资料", description = "昵称 2-20 字，空则回落「校园用户」；头像必须是本系统上传的 URL")
    @PutMapping("/profile")
    public Result<Void> updateProfile(@CurrentUser AuthPrincipal principal,
                                      @Valid @RequestBody ProfileRequest request) {
        userService.updateProfile(principal.uid(), request.nickname(), request.avatar());
        return Result.ok();
    }

    /**
     * 切换学校（API-A05）。返回新 token —— 旧 token 里的 schoolId 已经不对了，前端必须替换。
     */
    @Operation(summary = "切换学校", description = "必须用返回的新 token 替换本地 token")
    @PutMapping("/school")
    public Result<UserVO.SwitchSchoolResult> switchSchool(@CurrentUser AuthPrincipal principal,
                                                          @Valid @RequestBody SwitchSchoolRequest request) {
        return Result.ok(userService.switchSchool(principal.uid(), request.schoolId()));
    }

    @Operation(summary = "同意协议", description = "version 必须与 configs/public 的 agreementVersion 一致")
    @PostMapping("/agreement")
    public Result<UserVO.AgreementResult> acceptAgreement(@CurrentUser AuthPrincipal principal,
                                                          @Valid @RequestBody AgreementRequest request) {
        return Result.ok(userService.acceptAgreement(principal.uid(), request.version()));
    }

    /**
     * 绑定手机号（微信「手机号快捷验证」）。入参是前端
     * {@code button open-type=getPhoneNumber} 回调里的 code。
     */
    @Operation(summary = "绑定手机号", description = "getPhoneNumber 返回的 code，绑定后返回后4位")
    @PostMapping("/phone")
    public Result<UserVO.PhoneBindResult> bindPhone(@CurrentUser AuthPrincipal principal,
                                                    @Valid @RequestBody PhoneRequest request) {
        return Result.ok(userService.bindPhone(principal.uid(), request.code()));
    }

    /**
     * 退出登录（API-A07）。把当前 token 的 {@code jti} 写进 Redis 黑名单，TTL = 剩余有效期。
     *
     * <p>不返回任何数据：前端拿到 200 就清本地 token。
     */
    @Operation(summary = "退出登录", description = "服务端拉黑当前 token，前端清本地缓存")
    @PostMapping("/logout")
    public Result<Void> logout(@CurrentUser AuthPrincipal principal) {
        tokenBlacklist.revoke(principal);
        return Result.ok();
    }

    /**
     * 注销账号（API-A08）。前置校验进行中订单 / 未到账结算 / 处理中退款，
     * 通过后匿名化用户并下架在售商品；当前 token 一并拉黑，前端收到 200 再清本地态。
     */
    @Operation(summary = "注销账号", description = "confirmText 必须为「注销」；有进行中订单/未到账收入/处理中退款时拒绝")
    @DeleteMapping("/account")
    public Result<Void> deleteAccount(@CurrentUser AuthPrincipal principal,
                                      @Valid @RequestBody DeleteAccountRequest request) {
        userService.deleteAccount(principal.uid(), request.confirmText());
        tokenBlacklist.revoke(principal);
        return Result.ok();
    }

    // ------------------------------------------------------------------ 入参

    public record ProfileRequest(
            @Size(max = 20, message = "昵称最多 20 个字") String nickname,
            @Size(max = 255, message = "头像地址过长") String avatar) {
    }

    public record SwitchSchoolRequest(@NotNull(message = "请选择学校") Integer schoolId) {
    }

    public record AgreementRequest(@NotNull(message = "协议版本不能为空") String version) {
    }

    public record PhoneRequest(@NotNull(message = "手机号授权凭证缺失") String code) {
    }

    public record DeleteAccountRequest(@NotNull(message = "请输入注销确认") String confirmText) {
    }
}
