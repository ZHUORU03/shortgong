package com.campusmarket.app.module.wanted;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 求购域响应体。字段名与接口说明书 §4.9 逐字对齐。
 *
 * <p>{@code remainDays}、{@code viewCount}、{@code contactCount}、{@code weekNewCount}
 * 一律 {@code int}（全局 Long→String 会把计数变字符串，已踩过坑）。
 */
public final class WantedVO {

    private WantedVO() {
    }

    // ---------------------------------------------------------------- W01/W08 列表

    /**
     * @param remainDays 剩余有效天数（服务端算，前端不猜）
     * @param isMine     是否本人发布（广场里自己的帖不打「联系」按钮）
     */
    public record Card(String id, String title, BigDecimal budgetMin, BigDecimal budgetMax,
                       String categoryName, String condText, LocalDateTime publishAt,
                       int remainDays, boolean isMine, String description) {
    }

    public record Page(List<Card> list, String nextCursor, boolean hasMore) {
    }

    // ---------------------------------------------------------------- W02 详情

    /**
     * @param canContact 今日是否还能查看联系方式（false 时按钮置灰）
     * @param contactTip {@code canContact=false} 时的提示文案
     */
    public record Detail(String id, String title, String description,
                         BigDecimal budgetMin, BigDecimal budgetMax,
                         int categoryId, String categoryName, Integer condLevel, String condText,
                         String deliveryType, String status, String statusText,
                         LocalDateTime expireAt, int remainDays,
                         int viewCount, int contactCount, boolean isMine,
                         Publisher publisher, boolean canContact, String contactTip,
                         List<String> actions) {
    }

    public record Publisher(String id, String nickname, String avatar) {
    }

    // ---------------------------------------------------------------- W03 发布

    public record PublishResult(String id, LocalDateTime expireAt, String status) {
    }

    // ---------------------------------------------------------------- W04 联系

    /**
     * @param remainTodayCount 今日剩余查看次数
     */
    public record Contact(String phone, String wechat, String qq, int remainTodayCount) {
    }

    // ---------------------------------------------------------------- W05/W06/W07 操作

    public record OpResult(String status, String statusText, LocalDateTime time) {
    }

    public record RepublishResult(String id, LocalDateTime expireAt) {
    }

    // ---------------------------------------------------------------- W09 角标

    public record NewCount(int weekNewCount) {
    }
}
