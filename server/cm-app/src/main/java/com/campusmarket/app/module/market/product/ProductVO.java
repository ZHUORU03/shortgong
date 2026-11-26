package com.campusmarket.app.module.market.product;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 商品域所有响应结构（严格对齐 {@code document/api/06_接口设计说明书 §4.3}）。
 *
 * <p>纪律：
 * <ul>
 *   <li><b>金额一律 {@link BigDecimal}</b>：Jackson 默认序列化成 {@code 45.00}（保留两位），
 *       与契约「string，两位小数」一致。用 double 会出现 {@code 45.0} 或 {@code 44.999999}</li>
 *   <li><b>商品/用户 ID 用 String</b>：BIGINT 超过 2^53 时 JS 会截断，
 *       前端拿到的 id 与库里的不是同一个数，点进去就是「商品不存在」</li>
 *   <li><b>计数字段用 int</b>：全局 {@code Long → String} 是为了保护 ID，
 *       但会把 {@code viewCount} 这类计数也变成字符串，前端 {@code count > 0} 静默失效</li>
 *   <li><b>{@code isFavorite} 显式标注 {@code @JsonProperty}</b>：record 的 accessor 是
 *       {@code isFavorite()}，Jackson 有概率按 getter 规则剥掉 {@code is} 前缀输出成
 *       {@code favorite}，前端读不到。标注后行为确定</li>
 * </ul>
 */
public final class ProductVO {

    private ProductVO() {
    }

    // ------------------------------------------------------------- 列表

    /** {@code GET /products}、{@code /products/search} 的列表项 */
    public record ListItem(String id,
                           String title,
                           BigDecimal price,
                           BigDecimal origPrice,
                           String cover,
                           String condLevel,
                           String condText,
                           Integer schoolId,
                           @JsonProperty("isFavorite") boolean isFavorite,
                           LocalDateTime rankTime,
                           /** 发布时间：列表展示「2 小时前」用它；rankTime 是排序权重时间（分享会改它） */
                           LocalDateTime createTime) {
    }

    /** {@code GET /products} 响应：{@code nextCursor=null} 且 {@code hasMore=false} 表示到底了 */
    public record FeedResult(List<ListItem> list, String nextCursor, boolean hasMore) {
    }

    /**
     * {@code GET /products/search} 响应：额外带搜索词、总数与「发求购」引导。
     *
     * <p>{@code total} 用 {@code int} 而不是 {@code long}：全局把 {@code Long.TYPE} 序列化成了
     * 字符串（为了保护 ID），用 {@code long} 会让 {@code total} 变成 {@code "17"}，
     * 前端 {@code total > 0} 静默失效。校园单校商品量远达不到 int 上限。
     */
    public record SearchResult(List<ListItem> list,
                               String nextCursor,
                               boolean hasMore,
                               String kw,
                               int total,
                               boolean suggestWanted) {
    }

    // ------------------------------------------------------------- 详情

    /** 详情页图片项。{@code width/height} 可能为 null（发布时只收了 URL，没读文件尺寸） */
    public record ImageItem(String url, String thumbUrl, Integer width, Integer height) {
    }

    /** 详情页的学校方框 */
    public record SchoolBrief(Integer id, String name, String shortName) {
    }

    /** 详情页的卖家卡片 */
    public record SellerBrief(String id,
                              String nickname,
                              String avatar,
                              String schoolName,
                              LocalDate joinedAt,
                              Integer soldCount) {
    }

    /**
     * {@code GET /products/{id}}
     *
     * @param buyBlockedReason 不可购买原因；{@code null} 表示可以下单。**由服务端判定**，
     *                         前端只按有无值禁用按钮，不自己判断状态机
     * @param crossSchool      商品是否属于别的学校（服务端比对 token.schoolId）。
     *                         前端据此显示「跨校」横幅与切校弹窗（FR-305）
     * @param isOwner          是否本人发布（决定是否显示「管理」而非「购买」）
     */
    public record Detail(String id,
                         String title,
                         String description,
                         BigDecimal price,
                         BigDecimal origPrice,
                         String condLevel,
                         String condText,
                         Integer categoryId,
                         String categoryName,
                         List<ImageItem> images,
                         String deliveryType,
                         String deliveryText,
                         String meetPlace,
                         String status,
                         String statusText,
                         int viewCount,
                         int favoriteCount,
                         @JsonProperty("isFavorite") boolean isFavorite,
                         @JsonProperty("isOwner") boolean isOwner,
                         SchoolBrief school,
                         boolean crossSchool,
                         SellerBrief seller,
                         LocalDateTime publishedAt,
                         String buyBlockedReason) {
    }

    // -------------------------------------------------------- 发布 / 维护

    /** {@code POST /products}：只回三个字段，前端拿 id 跳详情 */
    public record CreateResult(String id, String status, LocalDateTime rankTime) {
    }

    /** {@code POST /products/{id}/on-shelf}、{@code off-shelf} */
    public record StatusResult(String status, String statusText) {
    }

    /** {@code GET /products/mine} 的列表项 */
    public record MineItem(String id,
                           String title,
                           BigDecimal price,
                           String cover,
                           String status,
                           String statusText,
                           int viewCount,
                           int favoriteCount,
                           List<String> actions,
                           String orderNo) {
    }

    /**
     * {@code GET /products/mine}
     *
     * @param counts 各状态数量，<b>四个键恒定存在</b>（没有的给 0），
     *               前端 tab 角标不用判空
     */
    public record MineResult(List<MineItem> list,
                             java.util.Map<String, Integer> counts,
                             String nextCursor,
                             boolean hasMore) {
    }

    // ------------------------------------------------------------ 收藏

    /** {@code POST/DELETE /products/{id}/favorite} */
    public record FavoriteResult(@JsonProperty("isFavorite") boolean isFavorite, int favoriteCount) {
    }

    /** {@code GET /favorites} 的列表项。{@code invalid=true} 时前端置灰不跳转（FR-210） */
    public record FavoriteItem(String productId,
                               String title,
                               BigDecimal price,
                               BigDecimal priceOnFavorite,
                               String cover,
                               String status,
                               Integer condLevel,
                               boolean invalid,
                               String invalidReason,
                               LocalDateTime favoritedAt) {
    }

    public record FavoriteListResult(List<FavoriteItem> list, String nextCursor, boolean hasMore) {
    }

    // ------------------------------------------------------------ 分享

    /**
     * {@code POST /products/{id}/share}
     *
     * @param boosted          本次是否真的获得了加权。<b>超限也返回 200 且 {@code code=0}</b>，
     *                         只是 {@code boosted=false}——用户感知为「已分享」，不弹错误
     * @param boostUntil       加权截止时间；未加权为 {@code null}
     * @param remainTodayCount 今日还剩几次有效分享
     */
    public record ShareResult(boolean boosted, LocalDateTime boostUntil, int remainTodayCount) {
    }

    // --------------------------------------------------------- 联系方式

    /** {@code GET /products/{id}/contact}：唯一能拿到商品联系方式的出口 */
    public record Contact(String phone, String wechat, String qq) {
    }
}
