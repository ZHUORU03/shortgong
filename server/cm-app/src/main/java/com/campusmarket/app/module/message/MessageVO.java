package com.campusmarket.app.module.message;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 消息域响应体。字段名与接口说明书 §4.10 逐字对齐。
 *
 * <p>{@code total}、{@code unreadTotal} 一律 {@code int}（全局 Long→String 会把计数变字符串）。
 */
public final class MessageVO {

    private MessageVO() {
    }

    // ---------------------------------------------------------------- M01 列表

    /**
     * @param targetPath 跳转路径；失效目标为 null（前端只展示文案不跳转）
     */
    public record Item(String id, String type, String title, String content,
                       String bizType, String bizId, String targetPath,
                       boolean isRead, LocalDateTime createdAt) {
    }

    public record Page(List<Item> list, String nextCursor, boolean hasMore) {
    }

    // ---------------------------------------------------------------- M02 未读数

    /**
     * @param total  未读总数（>99 前端显示 99+）
     * @param byType 各类型未读数，键为大写类型名（TRADE/SYSTEM/ALERT）
     */
    public record UnreadCount(int total, Map<String, Integer> byType) {
    }

    // ---------------------------------------------------------------- M03 单条已读

    public record ReadResult(int unreadTotal) {
    }
}
