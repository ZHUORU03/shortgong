package com.campusmarket.app.module.market.product;

import com.campusmarket.app.web.auth.AuthPrincipal;
import com.campusmarket.app.web.auth.CurrentUser;
import com.campusmarket.app.web.auth.PublicApi;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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

/**
 * 商品（接口说明书 §4.3，P02–P05、P09–P13）。
 *
 * <p>路径参数一律 {@code Long id}：{@code ct_product.id} 是 {@code BIGINT UNSIGNED}，
 * 用 {@code String} 接会在 Service 里到处做转换，用 {@code Integer} 则在 id 超过 21 亿时
 * 直接溢出。前端拿到的是字符串形式（响应里转成 String），传回来由 Spring 转 Long。
 *
 * <p><b>{@code /products/mine} 必须声明在 {@code /products/{id}} 之前</b>——虽然 Spring 的
 * 精确路径优先于路径变量，但把顺序写对能让读代码的人一眼看出没有歧义。
 */
@Tag(name = "products", description = "商品")
@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService productService;
    private final FavoriteService favoriteService;

    public ProductController(ProductService productService, FavoriteService favoriteService) {
        this.productService = productService;
        this.favoriteService = favoriteService;
    }

    // ---------------------------------------------------------------- 列表

    @PublicApi
    @Operation(summary = "商品列表（首页/分类页）",
            description = "游标分页；学校范围：登录用户取 token，游客取 schoolId 参数（v1.2），皆无返回 1007；带 token 时返回 isFavorite")
    @GetMapping
    public Result<ProductVO.FeedResult> feed(
            @CurrentUser(required = false) AuthPrincipal principal,
            @Parameter(description = "分类 ID，空=全部") @RequestParam(required = false) Integer categoryId,
            @Parameter(description = "NEW（默认）/PRICE_ASC/PRICE_DESC") @RequestParam(required = false) String sort,
            @RequestParam(required = false) String priceMin,
            @RequestParam(required = false) String priceMax,
            @Parameter(description = "成色逗号分隔，如 NEW,LIKE_NEW") @RequestParam(required = false) String condLevels,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit,
            @Parameter(description = "游客浏览学校（仅无 token 时生效；带 token 忽略）")
            @RequestParam(required = false) Integer guestSchoolId) {
        return Result.ok(productService.feed(schoolOf(principal, guestSchoolId), uidOf(principal), categoryId,
                sort, priceMin, priceMax, condLevels, cursor, limit));
    }

    @PublicApi
    @Operation(summary = "搜索商品", description = "1-50 字；% 与 _ 已转义；无结果时 suggestWanted=true；学校范围规则同列表")
    @GetMapping("/search")
    public Result<ProductVO.SearchResult> search(
            @CurrentUser(required = false) AuthPrincipal principal,
            @RequestParam String kw,
            @RequestParam(required = false) Integer categoryId,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String priceMin,
            @RequestParam(required = false) String priceMax,
            @RequestParam(required = false) String condLevels,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit,
            @Parameter(description = "游客浏览学校（仅无 token 时生效；带 token 忽略）")
            @RequestParam(required = false) Integer guestSchoolId) {
        return Result.ok(productService.search(schoolOf(principal, guestSchoolId), uidOf(principal), kw, categoryId,
                sort, priceMin, priceMax, condLevels, cursor, limit));
    }

    /**
     * 我的发布（API-P13）。必须登录，且只能看自己的——{@code sellerId} 来自 token。
     */
    @Operation(summary = "我的发布", description = "含各状态数量与可用操作；actions 由服务端算，前端不判断状态机")
    @GetMapping("/mine")
    public Result<ProductVO.MineResult> mine(@CurrentUser AuthPrincipal principal,
                                             @Parameter(description = "ON_SALE/OFF_SHELF/TRADING/SOLD，空=全部")
                                             @RequestParam(required = false) String status,
                                             @RequestParam(required = false) String cursor,
                                             @RequestParam(required = false) Integer limit) {
        return Result.ok(productService.mine(principal.uid(), status, cursor, limit));
    }

    // ---------------------------------------------------------------- 详情

    @PublicApi
    @Operation(summary = "商品详情",
            description = "跨校可看，crossSchool 由服务端判定；不返回任何联系方式")
    @GetMapping("/{id}")
    public Result<ProductVO.Detail> detail(@CurrentUser(required = false) AuthPrincipal principal,
                                           @PathVariable Long id) {
        return Result.ok(productService.detail(uidOf(principal), schoolOf(principal, null), id));
    }

    /**
     * 查看卖家联系方式（API-P05）。**唯一**能拿到联系方式的接口，20 次/日。
     */
    @Operation(summary = "查看卖家联系方式", description = "每次调用消耗 1 次配额，每日上限由 mk.product.contact.daily.limit 控制")
    @GetMapping("/{id}/contact")
    public Result<ProductVO.Contact> contact(@CurrentUser AuthPrincipal principal,
                                             @PathVariable Long id) {
        return Result.ok(productService.contact(principal.uid(), id));
    }

    // ------------------------------------------------------------ 发布与维护

    @Operation(summary = "发布商品",
            description = "schoolId 取自 token；价格低于下限返回 2005 且 data.minPrice；违禁词返回 1009 且 data.words")
    @PostMapping
    public Result<ProductVO.CreateResult> create(@CurrentUser AuthPrincipal principal,
                                                 @Valid @RequestBody ProductService.ProductRequest request) {
        return Result.ok(productService.create(principal.uid(), principal.schoolId(), request));
    }

    @Operation(summary = "编辑商品", description = "仅 ON_SALE/OFF_SHELF；images 缺省视为不改，传了则全量覆盖")
    @PutMapping("/{id}")
    public Result<Void> update(@CurrentUser AuthPrincipal principal,
                               @PathVariable Long id,
                               @Valid @RequestBody ProductService.ProductRequest request) {
        productService.update(principal.uid(), id, request);
        return Result.ok();
    }

    @Operation(summary = "上架", description = "OFF_SHELF → ON_SALE，刷新 onsale_time 与 rank_time")
    @PostMapping("/{id}/on-shelf")
    public Result<ProductVO.StatusResult> onShelf(@CurrentUser AuthPrincipal principal,
                                                  @PathVariable Long id) {
        return Result.ok(productService.onShelf(principal.uid(), id));
    }

    @Operation(summary = "下架", description = "ON_SALE → OFF_SHELF；交易中/已售出返回 3002")
    @PostMapping("/{id}/off-shelf")
    public Result<ProductVO.StatusResult> offShelf(@CurrentUser AuthPrincipal principal,
                                                   @PathVariable Long id) {
        return Result.ok(productService.offShelf(principal.uid(), id));
    }

    @Operation(summary = "删除商品", description = "逻辑删除；交易中/已售出返回 2007")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@CurrentUser AuthPrincipal principal, @PathVariable Long id) {
        productService.delete(principal.uid(), id);
        return Result.ok();
    }

    // ------------------------------------------------------------ 收藏与分享

    @Operation(summary = "收藏", description = "幂等；同时写入降价提醒基准价")
    @PostMapping("/{id}/favorite")
    public Result<ProductVO.FavoriteResult> favorite(@CurrentUser AuthPrincipal principal,
                                                     @PathVariable Long id) {
        return Result.ok(favoriteService.favorite(principal.uid(), id, true));
    }

    @Operation(summary = "取消收藏", description = "幂等；删行即退订降价提醒")
    @DeleteMapping("/{id}/favorite")
    public Result<ProductVO.FavoriteResult> unfavorite(@CurrentUser AuthPrincipal principal,
                                                       @PathVariable Long id) {
        return Result.ok(favoriteService.favorite(principal.uid(), id, false));
    }

    /**
     * 分享记录（API-P08）。**超限不报错**：{@code code=0} 但 {@code boosted=false}。
     */
    @Operation(summary = "分享记录（曝光加权）",
            description = "优先加权；同一商品仅 1 次、同一用户每日限次。未加权时仍返回 200，boosted=false")
    @PostMapping("/{id}/share")
    public Result<ProductVO.ShareResult> share(@CurrentUser AuthPrincipal principal,
                                               @PathVariable Long id,
                                               @Valid @RequestBody ShareRequest request) {
        return Result.ok(favoriteService.share(principal.uid(), id, request.channel()));
    }

    // ---------------------------------------------------------------- 内部

    private static Long uidOf(AuthPrincipal principal) {
        return principal == null ? null : principal.uid();
    }

    /**
     * 学校范围判定（v1.2 游客浏览）：
     * 登录用户一律以 token 内 schoolId 为准（guestSchoolId 被忽略，学校隔离不可被参数绕过）；
     * 游客（无 token）用 query 传入的 guestSchoolId；两者皆无返回 null，由 Service 抛 1007。
     */
    private static Integer schoolOf(AuthPrincipal principal, Integer guestSchoolId) {
        if (principal != null) {
            return principal.schoolId();
        }
        return guestSchoolId;
    }

    /** 分享渠道：FRIEND（好友）/TIMELINE（朋友圈）/COPY_LINK（复制链接） */
    public record ShareRequest(@NotBlank(message = "请指定分享渠道") String channel) {
    }
}
