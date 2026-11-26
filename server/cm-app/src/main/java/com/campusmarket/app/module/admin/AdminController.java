package com.campusmarket.app.module.admin;

import com.campusmarket.app.web.admin.AdminContext;
import com.campusmarket.app.web.admin.AdminContextResolver;
import com.campusmarket.app.web.admin.AdminOnly;
import com.campusmarket.app.web.admin.RequirePerm;
import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.app.web.auth.PublicApi;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 管理端：登录、退出、我的信息、操作日志、管理员与角色（AD01~AD03、AD36~AD41）。
 */
@Tag(name = "管理端-基础", description = "登录、退出、我的、操作日志、管理员、角色")
@RestController
@RequestMapping("/admin")
public class AdminController {

    private final AdminService adminService;
    private final AdminManageService adminManageService;

    public AdminController(AdminService adminService, AdminManageService adminManageService) {
        this.adminService = adminService;
        this.adminManageService = adminManageService;
    }

    public record LoginBody(@NotBlank String username, @NotBlank String password) {
    }

    @PublicApi
    @Operation(summary = "AD01 管理员登录", description = "连错 5 次锁 15 分钟")
    @PostMapping("/login")
    public Result<AdminVO.LoginResult> login(@jakarta.validation.Valid @RequestBody LoginBody body,
                                             HttpServletRequest request) {
        return Result.ok(adminService.login(body.username(), body.password(), clientIp(request)));
    }

    @AdminOnly
    @Operation(summary = "AD02 管理员退出", description = "token 入黑名单")
    @PostMapping("/logout")
    public Result<Void> logout(@CurrentUser AuthPrincipal principal) {
        adminService.logout(principal);
        return Result.ok();
    }

    @AdminOnly
    @Operation(summary = "AD03 我的信息", description = "管理员 + 菜单 + 权限码")
    @GetMapping("/me")
    public Result<AdminVO.MeResult> me(@CurrentUser AuthPrincipal principal) {
        AdminVO.AdminInfo info = adminService.me(principal.uid().intValue());
        return Result.ok(new AdminVO.MeResult(info, adminService.menus(info.roleCode())));
    }

    // ---------------------------------------------------------------- AD36 操作日志

    @AdminOnly
    @RequirePerm("log:view")
    @Operation(summary = "AD36 操作日志检索")
    @GetMapping("/logs")
    public Result<AdminVO.LogPage> logs(@AdminContextResolver AdminContext admin,
                                        @RequestParam(value = "adminId", required = false) Integer adminId,
                                        @RequestParam(value = "action", required = false) String action,
                                        @RequestParam(value = "targetType", required = false) String targetType,
                                        @RequestParam(value = "beginDate", required = false) LocalDate beginDate,
                                        @RequestParam(value = "endDate", required = false) LocalDate endDate,
                                        @RequestParam(value = "page", defaultValue = "1") int page,
                                        @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return Result.ok(adminManageService.logs(adminId, action, targetType, beginDate, endDate, page, pageSize));
    }

    // ---------------------------------------------------------------- AD37~AD39 管理员

    @AdminOnly
    @RequirePerm("admin:*")
    @Operation(summary = "AD37 管理员列表")
    @GetMapping("/admins")
    public Result<AdminVO.AdminPage> admins(@AdminContextResolver AdminContext admin,
                                            @RequestParam(value = "page", defaultValue = "1") int page,
                                            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return Result.ok(adminManageService.admins(page, pageSize));
    }

    public record CreateAdminBody(@NotBlank String username, @NotBlank String password,
                                  @NotBlank String realName, int roleId, Integer schoolId) {
    }

    @AdminOnly
    @RequirePerm("admin:*")
    @Operation(summary = "AD38 新增管理员", description = "仅全平台范围的管理员可操作")
    @PostMapping("/admins")
    public Result<AdminVO.AdminItem> createAdmin(@AdminContextResolver AdminContext admin,
                                                 @jakarta.validation.Valid @RequestBody CreateAdminBody body,
                                                 HttpServletRequest request) {
        return Result.ok(adminManageService.createAdmin(admin, body.username(), body.password(),
                body.realName(), body.roleId(), body.schoolId(), clientIp(request), request.getHeader("User-Agent")));
    }

    public record UpdateAdminBody(String realName, Integer roleId, Integer schoolId, Integer status) {
    }

    @AdminOnly
    @RequirePerm("admin:*")
    @Operation(summary = "AD39 修改管理员", description = "含启停；不提供改密（改密走重置流程）")
    @PutMapping("/admins/{id}")
    public Result<Void> updateAdmin(@AdminContextResolver AdminContext admin,
                                    @PathVariable Integer id,
                                    @RequestBody UpdateAdminBody body,
                                    HttpServletRequest request) {
        adminManageService.updateAdmin(admin, id, body.realName(), body.roleId(), body.schoolId(),
                body.status(), clientIp(request), request.getHeader("User-Agent"));
        return Result.ok();
    }

    // ---------------------------------------------------------------- AD40/AD41 角色

    @AdminOnly
    @RequirePerm("role:*")
    @Operation(summary = "AD40 角色与权限码")
    @GetMapping("/roles")
    public Result<List<AdminVO.RoleItem>> roles(@AdminContextResolver AdminContext admin) {
        return Result.ok(adminManageService.roles());
    }

    public record UpdateRoleBody(@jakarta.validation.constraints.NotBlank String permJson) {
    }

    @AdminOnly
    @RequirePerm("role:*")
    @Operation(summary = "AD41 修改角色权限", description = "整组替换 perm_json")
    @PutMapping("/roles/{id}")
    public Result<AdminVO.RoleItem> updateRole(@AdminContextResolver AdminContext admin,
                                               @PathVariable Integer id,
                                               @jakarta.validation.Valid @RequestBody UpdateRoleBody body,
                                               HttpServletRequest request) {
        return Result.ok(adminManageService.updateRole(admin, id, body.permJson(),
                clientIp(request), request.getHeader("User-Agent")));
    }

    private static String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return comma > 0 ? xff.substring(0, comma).trim() : xff.trim();
        }
        return request.getRemoteAddr();
    }
}
