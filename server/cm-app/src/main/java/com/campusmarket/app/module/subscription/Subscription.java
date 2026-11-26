package com.campusmarket.app.module.subscription;

import java.time.LocalDateTime;

/**
 * {@code ct_subscription} 实体：提醒订阅（关键词/分类/收藏降价/求购命中）。
 *
 * <p>{@code school_id} 创建时锁定：订阅是「本校上新/降价」的匹配条件，换学校要重订，
 * 不能跟着用户改学校漂移（否则关键词会匹配到新学校的商品，语义错误）。
 */
public class Subscription {

    private Long id;
    private Long userId;
    private Integer type;
    private Long targetId;
    private String keyword;
    private Integer schoolId;
    private Integer enabled;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Integer getType() {
        return type;
    }

    public void setType(Integer type) {
        this.type = type;
    }

    public Long getTargetId() {
        return targetId;
    }

    public void setTargetId(Long targetId) {
        this.targetId = targetId;
    }

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }

    public Integer getSchoolId() {
        return schoolId;
    }

    public void setSchoolId(Integer schoolId) {
        this.schoolId = schoolId;
    }

    public Integer getEnabled() {
        return enabled;
    }

    public void setEnabled(Integer enabled) {
        this.enabled = enabled;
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
