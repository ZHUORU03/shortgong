package com.campusmarket.app.module.trade.auth;

import java.time.LocalDateTime;

/**
 * 卖家收款钱包（{@code ct_user_wallet}）。
 *
 * <p>只存「能否免确认收款」这一件事，余额与流水不在这里：
 * 货款由结算单（{@code ct_settlement}）表达，钱包只是微信侧的授权状态。
 */
public class UserWallet {

    private Long id;
    private Long userId;
    private String openid;
    /** 0 未授权 1 授权中 2 已授权 */
    private String transferAuthStatus;
    private String outAuthorizationNo;
    private String authorizationId;
    private LocalDateTime authTime;
    private String lastTransferNo;
    private LocalDateTime lastTransferTime;
    private String failReason;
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

    public String getOpenid() {
        return openid;
    }

    public void setOpenid(String openid) {
        this.openid = openid;
    }

    public String getTransferAuthStatus() {
        return transferAuthStatus;
    }

    public void setTransferAuthStatus(String transferAuthStatus) {
        this.transferAuthStatus = transferAuthStatus;
    }

    public String getOutAuthorizationNo() {
        return outAuthorizationNo;
    }

    public void setOutAuthorizationNo(String outAuthorizationNo) {
        this.outAuthorizationNo = outAuthorizationNo;
    }

    public String getAuthorizationId() {
        return authorizationId;
    }

    public void setAuthorizationId(String authorizationId) {
        this.authorizationId = authorizationId;
    }

    public LocalDateTime getAuthTime() {
        return authTime;
    }

    public void setAuthTime(LocalDateTime authTime) {
        this.authTime = authTime;
    }

    public String getLastTransferNo() {
        return lastTransferNo;
    }

    public void setLastTransferNo(String lastTransferNo) {
        this.lastTransferNo = lastTransferNo;
    }

    public LocalDateTime getLastTransferTime() {
        return lastTransferTime;
    }

    public void setLastTransferTime(LocalDateTime lastTransferTime) {
        this.lastTransferTime = lastTransferTime;
    }

    public String getFailReason() {
        return failReason;
    }

    public void setFailReason(String failReason) {
        this.failReason = failReason;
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

    /** 是否可以直接走免确认转账 */
    public boolean isAuthorized() {
        return "2".equals(transferAuthStatus) && authorizationId != null && !authorizationId.isBlank();
    }
}
