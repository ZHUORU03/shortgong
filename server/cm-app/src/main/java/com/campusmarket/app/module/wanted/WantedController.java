package com.campusmarket.app.module.wanted;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.app.web.auth.PublicApi;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 求购接口（W01~W09）。
 *
 * <p>广场/详情/角标免鉴权（{@code @PublicApi} + {@code @CurrentUser(required=false)}）：
 * 未登录也能逛求购，但「是否本人」判断在登录时才有效（未登录恒 false）。
 *
 * <p><b>权限判断全在 Service</b>：发布/联系/解决/关闭/重发都按 {@code uid} 与发布人比对。
 */
@Tag(name = "求购", description = "发布、广场、详情、联系、解决、关闭、重发、我的、角标")
@RestController
@RequestMapping("/wanted")
public class WantedController {

    private final WantedService wantedService;

    public WantedController(WantedService wantedService) {
        this.wantedService = wantedService;
    }

    @PublicApi
    @Operation(summary = "求购广场", description = "免鉴权；只返回本校有效且未过期的求购；学校范围：登录取 token，游客取 guestSchoolId 参数（v1.2），皆无返回 1007")
    @GetMapping
    public Result<WantedVO.Page> feed(@CurrentUser(required = false) AuthPrincipal principal,
                                      @RequestParam(value = "categoryId", required = false) Integer categoryId,
                                      @RequestParam(value = "cursor", required = false) String cursor,
                                      @RequestParam(value = "limit", required = false) Integer limit,
                                      @RequestParam(value = "guestSchoolId", required = false)
                                      @Parameter(description = "游客浏览学校（仅无 token 时生效；带 token 忽略）") Integer guestSchoolId) {
        Integer schoolId = schoolOf(principal, guestSchoolId);
        Long uid = principal == null ? null : principal.uid();
        return Result.ok(wantedService.feed(schoolId, categoryId, cursor, limit, uid));
    }

    @PublicApi
    @Operation(summary = "求购详情", description = "免鉴权；不含完整联系方式（走 W04）")
    @GetMapping("/{id}")
    public Result<WantedVO.Detail> detail(@CurrentUser(required = false) AuthPrincipal principal,
                                          @PathVariable Long id) {
        Long uid = principal == null ? null : principal.uid();
        return Result.ok(wantedService.detail(id, uid));
    }

    @Operation(summary = "发布求购", description = "有效期 15 天；单用户同时有效上限 5 条")
    @PostMapping
    public Result<WantedVO.PublishResult> publish(@CurrentUser AuthPrincipal principal,
                                                  @Valid @RequestBody WantedRequest.Publish request) {
        return Result.ok(wantedService.publish(principal.uid(), principal.schoolId(), request));
    }

    @Operation(summary = "查看求购人联系方式", description = "单用户 10 次/日，成功后 contact_count+1 并留痕")
    @PostMapping("/{id}/contact")
    public Result<WantedVO.Contact> contact(@CurrentUser AuthPrincipal principal,
                                            @PathVariable Long id) {
        return Result.ok(wantedService.contact(id, principal.uid()));
    }

    @Operation(summary = "标记已解决（仅发布人）")
    @PostMapping("/{id}/resolve")
    public Result<WantedVO.OpResult> resolve(@CurrentUser AuthPrincipal principal,
                                             @PathVariable Long id) {
        return Result.ok(wantedService.resolve(id, principal.uid()));
    }

    @Operation(summary = "关闭求购（仅发布人）")
    @PostMapping("/{id}/close")
    public Result<WantedVO.OpResult> close(@CurrentUser AuthPrincipal principal,
                                           @PathVariable Long id,
                                           @RequestBody(required = false) WantedRequest.Close request) {
        String reason = request == null ? null : request.reason();
        return Result.ok(wantedService.close(id, principal.uid(), reason));
    }

    @Operation(summary = "重新发布（仅发布人，仅已解决/已过期/已关闭）")
    @PostMapping("/{id}/republish")
    public Result<WantedVO.RepublishResult> republish(@CurrentUser AuthPrincipal principal,
                                                      @PathVariable Long id) {
        return Result.ok(wantedService.republish(id, principal.uid()));
    }

    @Operation(summary = "我的求购", description = "含全部状态")
    @GetMapping("/mine")
    public Result<WantedVO.Page> mine(@CurrentUser AuthPrincipal principal,
                                      @RequestParam(value = "status", required = false) String status,
                                      @RequestParam(value = "cursor", required = false) String cursor,
                                      @RequestParam(value = "limit", required = false) Integer limit) {
        return Result.ok(wantedService.mine(principal.uid(), status, cursor, limit));
    }

    @PublicApi
    @Operation(summary = "求购角标", description = "本校近 7 天新增有效求购数；游客无 token 时按 guestSchoolId 参数统计（v1.2）")
    @GetMapping("/new-count")
    public Result<WantedVO.NewCount> newCount(@CurrentUser(required = false) AuthPrincipal principal,
                                              @RequestParam(value = "guestSchoolId", required = false)
                                              @Parameter(description = "游客浏览学校（仅无 token 时生效；带 token 忽略）") Integer guestSchoolId) {
        return Result.ok(wantedService.newCount(schoolOf(principal, guestSchoolId)));
    }

    /**
     * 学校范围判定（v1.2 游客浏览）：登录取 token，游客取参数，皆无返回 null（Service 抛 1007）。
     */
    private static Integer schoolOf(AuthPrincipal principal, Integer guestSchoolId) {
        if (principal != null) {
            return principal.schoolId();
        }
        return guestSchoolId;
    }
}
