package com.campusmarket.app.module.market.product;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 我的收藏（接口说明书 §4.3 P07）。
 *
 * <p>单独一个 Controller 是因为路径前缀不同（{@code /favorites} 而非 {@code /products}）。
 * 收藏/取消收藏仍在 {@link ProductController}（{@code /products/{id}/favorite}），
 * 这样「改某个商品」的操作都挂在商品的子路径下。
 */
@Tag(name = "favorites", description = "我的收藏")
@RestController
@RequestMapping("/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;

    public FavoriteController(FavoriteService favoriteService) {
        this.favoriteService = favoriteService;
    }

    @Operation(summary = "我的收藏",
            description = "失效商品置灰不跳转；invalid=true 时 invalidReason 给出原因")
    @GetMapping
    public Result<ProductVO.FavoriteListResult> list(@CurrentUser AuthPrincipal principal,
                                                     @RequestParam(required = false) String cursor,
                                                     @RequestParam(required = false) Integer limit) {
        return Result.ok(favoriteService.myFavorites(principal.uid(), cursor, limit));
    }
}
