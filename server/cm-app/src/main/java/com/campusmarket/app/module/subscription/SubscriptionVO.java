package com.campusmarket.app.module.subscription;

import java.util.List;

/**
 * 订阅域响应体。字段名与接口说明书 §4.10 逐字对齐。
 */
public final class SubscriptionVO {

    private SubscriptionVO() {
    }

    // ---------------------------------------------------------------- M05 订阅列表

    /**
     * 订阅列表：设置 + 关键词 + 分类 + 上限。
     *
     * <p>{@code settings} 与 M08 GET 同构（enabled + 免打扰时段 + 日上限），
     * 前端 P23 一次 M05 拿全，无需再调 M08。
     */
    public record ListView(Settings settings, List<Keyword> keywords,
                           List<CategorySub> categories, Limits limits) {
    }

    /** 提醒设置（M05 内嵌 + M08 独立返回，同构） */
    public record Settings(boolean enabled, String quietStart, String quietEnd, int dailyLimit) {
    }

    public record Keyword(String id, String keyword, int schoolId) {
    }

    public record CategorySub(String id, String targetId, String name) {
    }

    public record Limits(int keywordMax, int categoryMax) {
    }

    // ---------------------------------------------------------------- M06 新增订阅

    public record AddResult(String id, String type, String keyword, String targetId) {
    }

    // ---------------------------------------------------------------- M07 删除订阅

    /** 删除结果：仅回执，无额外字段 */
    public record DeleteResult(boolean deleted) {
    }

    // ---------------------------------------------------------------- M09 额度上报

    public record QuotaResult(String templateKey, int remainCount) {
    }
}
