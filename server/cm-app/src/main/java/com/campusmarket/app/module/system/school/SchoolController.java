package com.campusmarket.app.module.system.school;

import com.campusmarket.app.web.auth.PublicApi;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 学校（接口说明书 §4.2）。**整类免鉴权**——选校发生在登录之后、但选校页本身要能被未选校用户访问，
 * 且登录前就要展示学校列表。
 */
@Tag(name = "schools", description = "学校")
@PublicApi
@RestController
@RequestMapping("/schools")
public class SchoolController {

    private final SchoolService schoolService;

    public SchoolController(SchoolService schoolService) {
        this.schoolService = schoolService;
    }

    @Operation(summary = "学校列表（分组 + 热门）")
    @GetMapping
    public Result<SchoolVO.ListResult> list(@RequestParam(required = false) String kw,
                                            @RequestParam(required = false) String province) {
        return Result.ok(schoolService.list(kw, province));
    }

    @Operation(summary = "学校详情", description = "onSaleCount 用于切校弹窗显示「该校在售 N 件」")
    @GetMapping("/{id}")
    public Result<SchoolVO.Detail> detail(@PathVariable Integer id) {
        return Result.ok(schoolService.detail(id));
    }
}
