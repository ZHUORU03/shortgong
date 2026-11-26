package com.campusmarket.app.module.market.product;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 收藏（{@code ct_favorite}）。这张表同时是「降价提醒订阅」——删行即退订（FR-210）。
 */
@Mapper
public interface FavoriteMapper {

    /**
     * 收藏（API-P06）。{@code INSERT IGNORE} 让重复收藏直接命中唯一键被忽略，
     * 影响 0 行也算成功。
     *
     * <p><b>不先 SELECT 判断是否已收藏</b>：先查再插在并发下会双双通过检查然后一方撞键，
     * 还得再补一次异常处理。唯一键是数据库能给的最强保证，直接用。
     *
     * @return 影响行数；0 表示已收藏过（幂等成功）
     */
    @Insert("""
            INSERT IGNORE INTO ct_favorite (user_id, product_id, price_on_favorite)
            VALUES (#{uid}, #{productId}, #{price})
            """)
    int insertIgnore(@Param("uid") Long uid,
                     @Param("productId") Long productId,
                     @Param("price") java.math.BigDecimal price);

    @Delete("DELETE FROM ct_favorite WHERE user_id = #{uid} AND product_id = #{productId}")
    int delete(@Param("uid") Long uid, @Param("productId") Long productId);

    @Select("SELECT COUNT(*) FROM ct_favorite WHERE user_id = #{uid} AND product_id = #{productId}")
    int exists(@Param("uid") Long uid, @Param("productId") Long productId);

    /**
     * 批量判断是否已收藏（列表页 {@code isFavorite}）。
     *
     * <p>一次 {@code IN} 拿全部，绝不在循环里逐条查——20 条商品就是 20 次往返，
     * 这是最典型的 N+1。
     */
    @Select("""
            <script>
            SELECT product_id FROM ct_favorite
            WHERE user_id = #{uid} AND product_id IN
            <foreach collection="productIds" item="pid" open="(" separator="," close=")">#{pid}</foreach>
            </script>
            """)
    List<Long> selectFavoritedIds(@Param("uid") Long uid,
                                  @Param("productIds") Collection<Long> productIds);

    @Select("SELECT COUNT(*) FROM ct_favorite WHERE product_id = #{productId}")
    int countByProduct(@Param("productId") Long productId);

    /**
     * 我的收藏（API-P07）。游标走 {@code idx_user_time (user_id, create_time)}。
     *
     * <p>join {@code ct_product} 是 INNER JOIN：商品被物理删除（正常不会，都是逻辑删）
     * 时收藏行就成了孤儿，不展示即可，比 LEFT JOIN 出来一行全 null 更干净。
     */
    @Select("""
            <script>
            SELECT p.id, p.title, p.price, p.cover_url, p.status, p.cond_level,
                   f.price_on_favorite, f.create_time AS favorited_at
            FROM ct_favorite f
            JOIN ct_product p ON p.id = f.product_id
            WHERE f.user_id = #{uid}
              <if test="cursorTime != null">
                AND (#{cursorTime} &gt; f.create_time OR (#{cursorTime} = f.create_time AND #{cursorId} &gt; f.id))
              </if>
            ORDER BY f.create_time DESC, f.id DESC
            LIMIT #{fetch}
            </script>
            """)
    List<ProductSummaryRow> selectMyFavorites(@Param("uid") Long uid,
                                              @Param("cursorTime") LocalDateTime cursorTime,
                                              @Param("cursorId") Long cursorId,
                                              @Param("fetch") int fetch);

    /** 我的主页四格之一：收藏数（P16 overview 用）。 */
    @Select("SELECT COUNT(*) FROM ct_favorite WHERE user_id = #{uid}")
    long countByUser(@Param("uid") Long uid);
}
