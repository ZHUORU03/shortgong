package com.campusmarket.app.module.wanted;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code ct_wanted} 实体：求购（第二类供给，无订单无资金）。
 *
 * <p><b>{@code school_id} 创建后不可改</b>（BR-12）：求购归属发布时的学校，
 * 换学校要重新发布，而不是改一行数据——否则「本校求购」的隔离边界会被绕过。
 *
 * <p>联系方式三件套：手机号加密存 {@code contact_phone_cipher}，微信/QQ 明文存。
 * 手机号明文只允许在 Service 内短暂存在，绝不落日志。
 */
public class Wanted {

    private Long id;
    private Integer schoolId;
    private Long userId;
    private Integer categoryId;
    private String title;
    private BigDecimal budgetMin;
    private BigDecimal budgetMax;
    private Integer condLevel;
    private Integer deliveryType;
    private String description;
    private byte[] contactPhoneCipher;
    private String contactPhoneTail;
    private String contactWechat;
    private String contactQq;
    private Integer status;
    private LocalDateTime expireTime;
    private Integer viewCount;
    private Integer contactCount;
    private LocalDateTime resolveTime;
    private String closeReason;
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

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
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

    public BigDecimal getBudgetMin() {
        return budgetMin;
    }

    public void setBudgetMin(BigDecimal budgetMin) {
        this.budgetMin = budgetMin;
    }

    public BigDecimal getBudgetMax() {
        return budgetMax;
    }

    public void setBudgetMax(BigDecimal budgetMax) {
        this.budgetMax = budgetMax;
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

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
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

    public LocalDateTime getExpireTime() {
        return expireTime;
    }

    public void setExpireTime(LocalDateTime expireTime) {
        this.expireTime = expireTime;
    }

    public Integer getViewCount() {
        return viewCount;
    }

    public void setViewCount(Integer viewCount) {
        this.viewCount = viewCount;
    }

    public Integer getContactCount() {
        return contactCount;
    }

    public void setContactCount(Integer contactCount) {
        this.contactCount = contactCount;
    }

    public LocalDateTime getResolveTime() {
        return resolveTime;
    }

    public void setResolveTime(LocalDateTime resolveTime) {
        this.resolveTime = resolveTime;
    }

    public String getCloseReason() {
        return closeReason;
    }

    public void setCloseReason(String closeReason) {
        this.closeReason = closeReason;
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
}
