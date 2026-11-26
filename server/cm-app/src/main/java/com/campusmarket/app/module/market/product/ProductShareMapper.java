package com.campusmarket.app.module.market.product;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 分享记录（{@code ct_product_share}）。既是加权依据，也是限次的计数来源。
 *
 * <p><b>限次为什么查表而不是查 Redis</b>：Redis 计数器降级时会放行（见 {@code RateLimiter}），
 * 而分享加权是「能影响首页排名的资源」，Redis 抖一下就让一个用户狂刷 20 次加权，
 * 直接毁掉「新上」公平性。这里多一次走索引的 COUNT，换确定的行为。
 */
@Mapper
public interface ProductShareMapper {

    @Insert("""
            INSERT INTO ct_product_share (product_id, user_id, channel, boost_until)
            VALUES (#{productId}, #{uid}, #{channel}, #{boostUntil})
            """)
    int insert(@Param("productId") Long productId,
               @Param("uid") Long uid,
               @Param("channel") String channel,
               @Param("boostUntil") LocalDateTime boostUntil);

    /**
     * 该商品是否已经因分享加过权。
     *
     * <p>PRD D 方案写的是「同一商品仅 1 次」（不是每天 1 次）：一个商品只要被任何人分享过，
     * 就不再重复加权——否则卖家找 10 个同学各分享一次，就能把 rank_time 顶到 cap 上限，
     * 这等于把「分享」变成了可批量购买的置顶服务。
     */
    @Select("SELECT COUNT(*) FROM ct_product_share WHERE product_id = #{productId}")
    int countByProduct(@Param("productId") Long productId);

    /** 该用户今日有效分享次数（走 {@code idx_user_time}） */
    @Select("""
            SELECT COUNT(*) FROM ct_product_share
            WHERE user_id = #{uid} AND create_time >= CURDATE()
            """)
    int countTodayByUser(@Param("uid") Long uid);
}
