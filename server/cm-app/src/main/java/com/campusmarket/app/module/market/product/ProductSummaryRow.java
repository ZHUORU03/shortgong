package com.campusmarket.app.module.market.product;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 列表类查询的统一行（{@code GET /products}、{@code /products/search}、
 * {@code /products/mine}、{@code /favorites} 共用）。
 *
 * <p>四个列表要的字段有交集，用同一个行对象比四个 DTO 各写一遍省一半代码；
 * 用不到的字段留 null，**VO 转换时按接口分别取，不会把 null 字段透出去**。
 *
 * <p>为什么不用 record：MyBatis 默认用 setter 做映射，record 需要开启
 * {@code arg-name-based-constructor-auto-mapping} 并保证编译保留参数名，
 * 多一个全局配置就多一个「本地能跑、打包后参数名丢了」的坑。
 */
public class ProductSummaryRow {

    private Long id;
    private String title;
    private BigDecimal price;
    private BigDecimal origPrice;
    private String coverUrl;
    private Integer condLevel;
    private Integer schoolId;
    private LocalDateTime rankTime;
    private Integer status;
    private Integer viewCount;
    private Integer favoriteCount;
    private LocalDateTime createTime;

    /** 仅收藏列表：收藏时的价格与收藏时间 */
    private BigDecimal priceOnFavorite;
    private LocalDateTime favoritedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public BigDecimal getOrigPrice() {
        return origPrice;
    }

    public void setOrigPrice(BigDecimal origPrice) {
        this.origPrice = origPrice;
    }

    public String getCoverUrl() {
        return coverUrl;
    }

    public void setCoverUrl(String coverUrl) {
        this.coverUrl = coverUrl;
    }

    public Integer getCondLevel() {
        return condLevel;
    }

    public void setCondLevel(Integer condLevel) {
        this.condLevel = condLevel;
    }

    public Integer getSchoolId() {
        return schoolId;
    }

    public void setSchoolId(Integer schoolId) {
        this.schoolId = schoolId;
    }

    public LocalDateTime getRankTime() {
        return rankTime;
    }

    public void setRankTime(LocalDateTime rankTime) {
        this.rankTime = rankTime;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public Integer getViewCount() {
        return viewCount;
    }

    public void setViewCount(Integer viewCount) {
        this.viewCount = viewCount;
    }

    public Integer getFavoriteCount() {
        return favoriteCount;
    }

    public void setFavoriteCount(Integer favoriteCount) {
        this.favoriteCount = favoriteCount;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public BigDecimal getPriceOnFavorite() {
        return priceOnFavorite;
    }

    public void setPriceOnFavorite(BigDecimal priceOnFavorite) {
        this.priceOnFavorite = priceOnFavorite;
    }

    public LocalDateTime getFavoritedAt() {
        return favoritedAt;
    }

    public void setFavoritedAt(LocalDateTime favoritedAt) {
        this.favoritedAt = favoritedAt;
    }
}
