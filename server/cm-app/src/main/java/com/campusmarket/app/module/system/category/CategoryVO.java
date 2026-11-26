package com.campusmarket.app.module.system.category;

import java.util.List;

/** 分类 VO，严格对齐接口说明书 §4.3 API-P01。 */
public final class CategoryVO {

    private CategoryVO() {
    }

    /**
     * @param onSaleCount 当前学校在售数；未选校恒为 0（前端据此把角标隐藏）
     *
     * <p>{@code int} 而不是 {@code long}：全局 {@code JacksonConfig} 把 Long 序列化成字符串
     * （为了 BIGINT 主键不丢精度），计数用 long 会变成 {@code "0"}，
     * 前端 {@code count > 0} 判断失效。在售数与订单数永远进不了 21 亿。
     */
    public record Item(Integer id, String name, String icon, int onSaleCount) {
    }

    public record ListResult(List<Item> list) {
    }
}
