package com.campusmarket.common.api;

/**
 * 游标分页结果（C 端列表统一用这个，管理端才用 page/pageSize）。
 *
 * <p>为什么不用 page/offset：深度翻页时 {@code LIMIT 10000,20} 会让 InnoDB 扫 10020 行；
 * 游标是 {@code WHERE (rank_time,id) < (?,?)} 直接走索引定位。商品流、订单、消息都是无界列表，
 * 必须游标。
 *
 * @param items      当前页数据
 * @param nextCursor 下一页游标，{@code null} 表示没有更多
 * @param hasMore    是否还有下一页（与 nextCursor 冗余，方便前端判断）
 */
public record PageResult<T>(java.util.List<T> items, String nextCursor, boolean hasMore) {

    public static <T> PageResult<T> empty() {
        return new PageResult<>(java.util.List.of(), null, false);
    }

    public static <T> PageResult<T> of(java.util.List<T> items, String nextCursor) {
        return new PageResult<>(items, nextCursor, nextCursor != null);
    }
}
