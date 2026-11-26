package com.campusmarket.app.module.system.user;

import java.time.LocalDateTime;

/**
 * 用户（{@code ct_user}）。
 *
 * <p>注意 {@code phoneCipher} 是 {@code VARBINARY}，映射成 {@code byte[]}：
 * 手机号明文**只允许在 Service 内部短暂存在于 char[]/String 中，且绝不落日志**。
 */
public class User {

    private Long id;
    private String openid;
    private String unionid;
    private String nickname;
    private String avatar;
    private Integer schoolId;
    private byte[] phoneCipher;
    private String phoneHash;
    private String phoneTail;
    /** 0 正常 1 封禁 2 已注销 */
    private Integer status;
    /** 提醒总开关 1 开 0 关 */
    private Integer alertEnabled;
    /** 已同意的协议版本，空=未同意 */
    private String agreementVersion;
    private LocalDateTime agreementTime;
    private LocalDateTime lastLoginTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOpenid() {
        return openid;
    }

    public void setOpenid(String openid) {
        this.openid = openid;
    }

    public String getUnionid() {
        return unionid;
    }

    public void setUnionid(String unionid) {
        this.unionid = unionid;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getAvatar() {
        return avatar;
    }

    public void setAvatar(String avatar) {
        this.avatar = avatar;
    }

    public Integer getSchoolId() {
        return schoolId;
    }

    public void setSchoolId(Integer schoolId) {
        this.schoolId = schoolId;
    }

    public byte[] getPhoneCipher() {
        return phoneCipher;
    }

    public void setPhoneCipher(byte[] phoneCipher) {
        this.phoneCipher = phoneCipher;
    }

    public String getPhoneHash() {
        return phoneHash;
    }

    public void setPhoneHash(String phoneHash) {
        this.phoneHash = phoneHash;
    }

    public String getPhoneTail() {
        return phoneTail;
    }

    public void setPhoneTail(String phoneTail) {
        this.phoneTail = phoneTail;
    }

    public Integer getStatus() {
        return status;
    }

    public void setStatus(Integer status) {
        this.status = status;
    }

    public Integer getAlertEnabled() {
        return alertEnabled;
    }

    public void setAlertEnabled(Integer alertEnabled) {
        this.alertEnabled = alertEnabled;
    }

    public String getAgreementVersion() {
        return agreementVersion;
    }

    public void setAgreementVersion(String agreementVersion) {
        this.agreementVersion = agreementVersion;
    }

    public LocalDateTime getAgreementTime() {
        return agreementTime;
    }

    public void setAgreementTime(LocalDateTime agreementTime) {
        this.agreementTime = agreementTime;
    }

    public LocalDateTime getLastLoginTime() {
        return lastLoginTime;
    }

    public void setLastLoginTime(LocalDateTime lastLoginTime) {
        this.lastLoginTime = lastLoginTime;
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

    /** 是否绑过手机号 —— 只看 phone_hash，避免为了判空去解密 */
    public boolean hasPhone() {
        return phoneHash != null && !phoneHash.isBlank();
    }
}
