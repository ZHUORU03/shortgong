package com.campusmarket.app.module.market.product;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商品详情行（{@code GET /products/{id}}）：一次 join 把商品、学校、分类、卖家全取出来。
 *
 * <p><b>为什么一次 join 而不是分三次查</b>：详情页是最热页面，三次往返在 2 vCPU 的机器上
 * 会明显拉高 p99；而且这四张表的关联键都是主键，join 代价可以忽略。
 *
 * <p>{@code soldCount} 用子查询而不是冗余列：冗余计数要跟订单状态机同步，
 * 是所有数据不一致 bug 的温床（用户表上已经有同样的决定，见 {@code UserMapper.countSold}）。
 *
 * <p><b>不带 {@code contactPhoneCipher}</b>：详情接口绝不返回联系方式，连密文也不该出现在
 * 这个对象里，避免哪天有人顺手加进 VO。
 */
public class ProductDetailRow {

    // ---------------- ct_product ----------------
    private Long id;
    private Integer schoolId;
    private Long sellerId;
    private Integer categoryId;
    private String title;
    private String description;
    private BigDecimal price;
    private BigDecimal origPrice;
    private Integer condLevel;
    private Integer deliveryType;
    private String meetPlace;
    private Integer status;
    private Integer viewCount;
    private Integer favoriteCount;
    private LocalDateTime rankTime;
    private LocalDateTime createTime;

    // ---------------- ct_category ----------------
    private String categoryName;

    // ---------------- ct_school（商品所属） ----------------
    private String schoolName;
    private String schoolShortName;

    // ---------------- ct_user（卖家） ----------------
    private String sellerNickname;
    private String sellerAvatar;
    private String sellerSchoolName;
    private LocalDateTime sellerJoinedAt;
    private Integer soldCount;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Integer getSchoolId() {
        return schoolId;
    }

    public void setSchoolId(Integer schoolId) {
        this.schoolId = schoolId;
    }

    public Long getSellerId() {
        return sellerId;
    }

    public void setSellerId(Long sellerId) {
        this.sellerId = sellerId;
    }

    public Integer getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Integer categoryId) {
        this.categoryId = categoryId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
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

    public Integer getCondLevel() {
        return condLevel;
    }

    public void setCondLevel(Integer condLevel) {
        this.condLevel = condLevel;
    }

    public Integer getDeliveryType() {
        return deliveryType;
    }

    public void setDeliveryType(Integer deliveryType) {
        this.deliveryType = deliveryType;
    }

    public String getMeetPlace() {
        return meetPlace;
    }

    public void setMeetPlace(String meetPlace) {
        this.meetPlace = meetPlace;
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

    public LocalDateTime getRankTime() {
        return rankTime;
    }

    public void setRankTime(LocalDateTime rankTime) {
        this.rankTime = rankTime;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public void setCategoryName(String categoryName) {
        this.categoryName = categoryName;
    }

    public String getSchoolName() {
        return schoolName;
    }

    public void setSchoolName(String schoolName) {
        this.schoolName = schoolName;
    }

    public String getSchoolShortName() {
        return schoolShortName;
    }

    public void setSchoolShortName(String schoolShortName) {
        this.schoolShortName = schoolShortName;
    }

    public String getSellerNickname() {
        return sellerNickname;
    }

    public void setSellerNickname(String sellerNickname) {
        this.sellerNickname = sellerNickname;
    }

    public String getSellerAvatar() {
        return sellerAvatar;
    }

    public void setSellerAvatar(String sellerAvatar) {
        this.sellerAvatar = sellerAvatar;
    }

    public String getSellerSchoolName() {
        return sellerSchoolName;
    }

    public void setSellerSchoolName(String sellerSchoolName) {
        this.sellerSchoolName = sellerSchoolName;
    }

    public LocalDateTime getSellerJoinedAt() {
        return sellerJoinedAt;
    }

    public void setSellerJoinedAt(LocalDateTime sellerJoinedAt) {
        this.sellerJoinedAt = sellerJoinedAt;
    }

    public Integer getSoldCount() {
        return soldCount;
    }

    public void setSoldCount(Integer soldCount) {
        this.soldCount = soldCount;
    }
}
