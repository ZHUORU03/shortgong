package com.campusmarket.app.module.admin;

import com.campusmarket.app.web.admin.AdminContext;
import com.campusmarket.app.web.admin.AdminContextResolver;
import com.campusmarket.app.web.admin.AdminOnly;
import com.campusmarket.app.web.admin.RequirePerm;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 管理端：学校、分类、系统参数（AD04~AD11、AD32~AD33）。
 */
@Tag(name = "管理端-学校/分类/配置", description = "学校 CRUD、分类 CRUD、参数查改")
@RestController
@RequestMapping("/admin")
public class AdminSystemController {

    private final AdminSystemService systemService;

    public AdminSystemController(AdminSystemService systemService) {
        this.systemService = systemService;
    }

    // ---------------------------------------------------------------- 学校 AD04~AD07

    @AdminOnly
    @RequirePerm("school:*")
    @Operation(summary = "AD04 学校列表", description = "含用户/商品关联数")
    @GetMapping("/schools")
    public Result<AdminVO.SchoolPage> schools(@RequestParam(value = "kw", required = false) String kw,
                                              @RequestParam(value = "status", required = false) Integer status,
                                              @RequestParam(value = "page", defaultValue = "1") int page,
                                              @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        return Result.ok(systemService.schools(kw, status, page, pageSize));
    }

    public record SchoolBody(@NotBlank String name, String shortName, @NotBlank String province,
                             String city, String pinyin, Integer sort, Integer isHot, Integer status) {
    }

    @AdminOnly
    @RequirePerm("school:*")
    @Operation(summary = "AD05 新增学校")
    @PostMapping("/schools")
    public Result<Map<String, Object>> createSchool(@AdminContextResolver AdminContext admin,
                                                    @jakarta.validation.Valid @RequestBody SchoolBody body,
                                                    HttpServletRequest request) {
        SchoolRow row = new SchoolRow();
        row.setName(body.name());
        row.setShortName(orEmpty(body.shortName()));
        row.setProvince(body.province());
        row.setCity(orEmpty(body.city()));
        row.setPinyin(orEmpty(body.pinyin()));
        row.setSort(body.sort() == null ? 0 : body.sort());
        row.setIsHot(body.isHot() == null ? 0 : body.isHot());
        return Result.ok(systemService.createSchool(admin, row, ip(request), ua(request)));
    }

    @AdminOnly
    @RequirePerm("school:*")
    @Operation(summary = "AD06 修改学校")
    @PutMapping("/schools/{id}")
    public Result<Void> updateSchool(@AdminContextResolver AdminContext admin,
                                     @PathVariable Integer id,
                                     @RequestBody SchoolBody body,
                                     HttpServletRequest request) {
        SchoolRow row = new SchoolRow();
        row.setName(body.name());
        row.setShortName(body.shortName());
        row.setProvince(body.province());
        row.setCity(body.city());
        row.setPinyin(body.pinyin());
        row.setSort(body.sort());
        row.setIsHot(body.isHot());
        row.setStatus(body.status());
        systemService.updateSchool(admin, id, row, ip(request), ua(request));
        return Result.ok();
    }

    @AdminOnly
    @RequirePerm("school:*")
    @Operation(summary = "AD07 删除学校", description = "有关联数据返回 1003，只能停用")
    @DeleteMapping("/schools/{id}")
    public Result<Void> deleteSchool(@AdminContextResolver AdminContext admin,
                                     @PathVariable Integer id,
                                     HttpServletRequest request) {
        systemService.deleteSchool(admin, id, ip(request), ua(request));
        return Result.ok();
    }

    // ---------------------------------------------------------------- 分类 AD08~AD11

    @AdminOnly
    @RequirePerm("category:*")
    @Operation(summary = "AD08 分类列表", description = "含在售商品数")
    @GetMapping("/categories")
    public Result<List<Map<String, Object>>> categories() {
        return Result.ok(systemService.categories());
    }

    public record CategoryBody(@NotBlank String name, String icon, Integer sort, Integer status) {
    }

    @AdminOnly
    @RequirePerm("category:*")
    @Operation(summary = "AD09 新增分类")
    @PostMapping("/categories")
    public Result<Map<String, Object>> createCategory(@AdminContextResolver AdminContext admin,
                                                      @jakarta.validation.Valid @RequestBody CategoryBody body,
                                                      HttpServletRequest request) {
        CategoryRow row = new CategoryRow();
        row.setName(body.name());
        row.setIcon(orEmpty(body.icon()));
        row.setSort(body.sort() == null ? 0 : body.sort());
        return Result.ok(systemService.createCategory(admin, row, ip(request), ua(request)));
    }

    @AdminOnly
    @RequirePerm("category:*")
    @Operation(summary = "AD10 修改分类")
    @PutMapping("/categories/{id}")
    public Result<Void> updateCategory(@AdminContextResolver AdminContext admin,
                                       @PathVariable Integer id,
                                       @RequestBody CategoryBody body,
                                       HttpServletRequest request) {
        CategoryRow row = new CategoryRow();
        row.setName(body.name());
        row.setIcon(body.icon());
        row.setSort(body.sort());
        row.setStatus(body.status());
        systemService.updateCategory(admin, id, row, ip(request), ua(request));
        return Result.ok();
    }

    @AdminOnly
    @RequirePerm("category:*")
    @Operation(summary = "AD11 删除分类", description = "有商品返回 1003，只能停用")
    @DeleteMapping("/categories/{id}")
    public Result<Void> deleteCategory(@AdminContextResolver AdminContext admin,
                                       @PathVariable Integer id,
                                       HttpServletRequest request) {
        systemService.deleteCategory(admin, id, ip(request), ua(request));
        return Result.ok();
    }

    // ---------------------------------------------------------------- 配置 AD32/AD33

    @AdminOnly
    @RequirePerm("config:*")
    @Operation(summary = "AD32 参数列表", description = "键搜索；42 条初始键")
    @GetMapping("/configs")
    public Result<List<Map<String, Object>>> configs(@RequestParam(value = "kw", required = false) String kw) {
        return Result.ok(systemService.configs(kw));
    }

    public record ConfigBody(@NotBlank String value) {
    }

    @AdminOnly
    @RequirePerm("config:*")
    @Operation(summary = "AD33 修改参数值", description = "不允许新增键（键不存在 9004）")
    @PutMapping("/configs/{key}")
    public Result<Void> updateConfig(@AdminContextResolver AdminContext admin,
                                     @PathVariable String key,
                                     @jakarta.validation.Valid @RequestBody ConfigBody body,
                                     HttpServletRequest request) {
        systemService.updateConfig(admin, key, body.value(), ip(request), ua(request));
        return Result.ok();
    }

    private static String orEmpty(String v) {
        return v == null ? "" : v;
    }

    private static String ip(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            int comma = xff.indexOf(',');
            return comma > 0 ? xff.substring(0, comma).trim() : xff.trim();
        }
        return request.getRemoteAddr();
    }

    private static String ua(HttpServletRequest request) {
        String ua = request.getHeader("User-Agent");
        return ua == null ? "" : (ua.length() > 255 ? ua.substring(0, 255) : ua);
    }
}
