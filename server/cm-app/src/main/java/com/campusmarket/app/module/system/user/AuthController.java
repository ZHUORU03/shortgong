package com.campusmarket.app.module.system.user;

import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.app.web.auth.PublicApi;
import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证入口。只放登录——**任何以后想加进这里的接口，先想清楚它是否真的免鉴权**。
 */
@Tag(name = "auth", description = "微信登录")
@RestController
@RequestMapping("/auth")
public class AuthController {

    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    /**
     * 微信登录（API-A01）。
     *
     * @param request {@code agreementAccepted=false} 直接 1107，不建号
     */
    @PublicApi
    @Operation(summary = "微信登录", description = "code 为 wx.login 返回值；未勾选协议返回 1107，不建号")
    @PostMapping("/login")
    public Result<UserVO.LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(userService.login(request.code(), request.agreementAccepted()));
    }

    /**
     * 登录入参。
     *
     * <p>{@code agreementAccepted} 用包装类型 {@code Boolean} 而不是 {@code boolean}：
     * 缺字段时能靠 {@code @NotNull} 报 1001，而不是被静默当成 false 回一个 1107
     * （那会让前端以为是「协议没勾」而不是「请求体少了字段」，排查方向直接跑偏）。
     */
    public record LoginRequest(
            @NotBlank(message = "缺少登录凭证") String code,
            @NotNull(message = "请先阅读并同意用户协议") Boolean agreementAccepted) {
    }
}
