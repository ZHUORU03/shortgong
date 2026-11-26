package com.campusmarket.app.module.market.product;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商品（{@code ct_product}）。
 *
 * <p>{@code contactPhoneCipher} 是 {@code VARBINARY} 映射出的密文，
 * <b>任何 VO 都不允许直接带这个字段</b>——它只能经 {@code GET /products/{id}/contact}
 * 或订单详情（支付后）解密后以明文返回。
 *
 * <p>{@code price} 用 {@link BigDecimal} 而不是 double：金额用浮点做比较与相加会产生
 * 0.1+0.2≠0.3 这类误差，而下单要拿它和配置的最低可售价做比较。库列是 {@code DECIMAL(10,2)}。
 */
public class Product {

    private Long id;
    /** 归属学校，创建后不可改（BR-07）；只能来自 token，不接受请求体 */
    private Integer schoolId;
    private Long sellerId;
    private Integer categoryId;
    private String title;
    private String description;
    private BigDecimal price;
    private BigDecimal origPrice;
    /** 1全新 2几乎全新 3轻微使用 4明显使用 */
    private Integer condLevel;
    private String coverUrl;
    private Integer imageCount;
    /** 0面交 1校内自提 */
    private Integer deliveryType;
    private String meetPlace;
    private byte[] contactPhoneCipher;
    private String contactPhoneTail;
    private String contactWechat;
    private String contactQq;
    /** 0在售 1已下架 2交易中 3已售出 4违规下架 5已删除 */
    private Integer status;
    private String statusReason;
    private Integer viewCount;
    private Integer favoriteCount;
    private LocalDateTime rankTime;
    private LocalDateTime onsaleTime;
    private LocalDateTime soldTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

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

    public String getCoverUrl() {
        return coverUrl;
    }

    public void setCoverUrl(String coverUrl) {
        this.coverUrl = coverUrl;
    }

    public Integer getImageCount() {
        return imageCount;
    }

    public void setImageCount(Integer imageCount) {
        this.imageCount = imageCount;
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

    public byte[] getContactPhoneCipher() {
        return contactPhoneCipher;
    }

    public void setContactPhoneCipher(byte[] contactPhoneCipher) {
        this.contactPhoneCipher = contactPhoneCipher;
    }

    public String getContactPhoneTail() {
        return contactPhoneTail;
    }

    public void setContactPhoneTail(String contactPhoneTail) {
        this.contactPhoneTail = contactPhoneTail;
    }

    public String getContactWechat() {
        return contactWechat;
    }

    public void setContactWechat(String contactWechat) {
        this.contactWechat = contactWechat;
    }

    public String getContactQq() {
        return contactQq;
    }

    public void setContactQq(String contactQq) {
        this.contactQq = contactQq;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public String getStatusReason() {
        return statusReason;
    }

    public void setStatusReason(String statusReason) {
        this.statusReason = statusReason;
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

    public LocalDateTime getOnsaleTime() {
        return onsaleTime;
    }

    public void setOnsaleTime(LocalDateTime onsaleTime) {
        this.onsaleTime = onsaleTime;
    }

    public LocalDateTime getSoldTime() {
        return soldTime;
    }

    public void setSoldTime(LocalDateTime soldTime) {
        this.soldTime = soldTime;
    }

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }

    /** 当前状态枚举，调用方不必自己判 null */
    public ProductEnums.Status statusEnum() {
        return ProductEnums.Status.of(status);
    }
}
