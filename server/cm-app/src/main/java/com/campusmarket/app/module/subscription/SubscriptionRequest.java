package com.campusmarket.app.module.subscription;

import jakarta.validation.constraints.Size;

/**
 * 订阅域请求体。
 */
public final class SubscriptionRequest {

    private SubscriptionRequest() {
    }

    /**
     * M06 新增订阅。
     *
     * <p>{@code keyword} 只对 {@code type=KEYWORD} 必填（2-20 字），
     * {@code targetId} 只对 {@code type=CATEGORY} 必填（分类 ID）。
     * 两者互斥，由 Service 校验，不在 Bean Validation 层硬编码（跨字段约束）。
     */
    public record Add(String type,
                      @Size(max = 20, message = "关键词不能超过 20 字") String keyword,
                      Integer targetId) {
    }

    /**
     * M08 PUT 提醒设置。
     */
    public record UpdateSettings(boolean enabled) {
    }

    /**
     * M09 订阅额度上报。
     */
    public record ReportQuota(String templateKey) {
    }
}
