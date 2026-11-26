package com.campusmarket.app.module.trade.auth;

/**
 * 收款授权接口响应体。
 */
public final class TransferAuthVO {

    private TransferAuthVO() {
    }

    /**
     * @param status      0 未授权 / 1 授权中 / 2 已授权
     * @param enabled     商家转账是否已开通配置；false 时前端跳过授权强门槛（本地开发环境）
     */
    public record Status(int status, boolean authorized, boolean enabled, String authorizationId) {
    }

    /** @param packageInfo 拉起 {@code wx.requestMerchantTransfer} 的 package；已授权时为 null */
    public record Init(String outAuthorizationNo, String packageInfo, int status) {
    }

    public record Reset(int status) {
    }
}
