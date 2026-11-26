package com.campusmarket.app.module.trade.order;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 联系方式查看留痕（{@code ct_contact_view}）。
 *
 * <p><b>为什么要单独一张表</b>，而不是写进 {@code ct_order_log}：
 * 后者是「订单状态流转日志」，详情页的时间线直接由它渲染。把「谁看了谁的号码」
 * 混进去，用户会在时间线上看到一条「查看对方联系方式」的节点——
 * 既不是状态流转，也暴露了双方的查看动作（知道对方刚看过自己号码，容易引发骚扰）。
 *
 * <p>而争议场景（「他约了我又没来」「他骚扰我」）恰恰需要「谁在什么时候看了号码」这个证据，
 * 所以必须落库、必须能按订单和按人检索，只是不能出现在时间线上。
 *
 * <p>{@code biz_type} 预留 {@code WANTED}（求购联系方式查看，档 6 复用），
 * 这样一张表同时服务于「订单」与「求购」两类留痕，不用建两张几乎一样的表。
 */
@Mapper
public interface ContactViewLogMapper {

    String BIZ_ORDER = "ORDER";

    @Insert("""
            INSERT INTO ct_contact_view (biz_type, biz_id, viewer_id, viewed_id)
            VALUES (#{bizType}, #{bizId}, #{viewerId}, #{viewedId})
            """)
    int insert(@Param("bizType") String bizType,
               @Param("bizId") Long bizId,
               @Param("viewerId") Long viewerId,
               @Param("viewedId") Long viewedId);

    /** 订单场景的便捷入口；失败不抛出（见调用点：留痕失败不能挡住用户看号码） */
    default int order(Long orderId, Long viewerId, Long viewedId) {
        return insert(BIZ_ORDER, orderId, viewerId, viewedId);
    }
}
