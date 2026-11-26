package com.campusmarket.app.module.system.category;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.app.web.auth.PublicApi;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分类（接口说明书 §4.3 API-P01）。免鉴权，但**带了 token 就按 token 的 schoolId 统计在售数**。
 */
@Tag(name = "categories", description = "商品分类")
@RestController
@RequestMapping("/categories")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @PublicApi
    @Operation(summary = "分类列表", description = "onSaleCount 按 token 的 schoolId 统计；未选校为 0")
    @GetMapping
    public Result<CategoryVO.ListResult> list(@CurrentUser(required = false) AuthPrincipal principal) {
        Integer schoolId = principal == null ? null : principal.schoolId();
        return Result.ok(categoryService.list(schoolId));
    }
}
