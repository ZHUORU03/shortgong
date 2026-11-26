package com.campusmarket.app.module.market.product;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 商品图片（{@code ct_product_image}）。
 *
 * <p><b>编辑时先删后插</b>（全量覆盖）而不是逐条 diff：图片顺序是用户拖出来的，
 * diff 的收益（少两次 DELETE）远小于「顺序错乱」的风险，而且 9 条以内本来就没有性能问题。
 */
@Mapper
public interface ProductImageMapper {

    /**
     * 批量插入。{@code <foreach>} 拼一条 INSERT 而不是循环调 9 次：
     * 9 次往返在容器网络里约 9ms，一条 1ms。
     */
    @Insert("""
            <script>
            INSERT INTO ct_product_image (product_id, url, thumb_url, sort, width, height)
            VALUES
            <foreach collection="images" item="img" separator=",">
              (#{img.productId}, #{img.url}, #{img.thumbUrl}, #{img.sort},
               #{img.width,jdbcType=SMALLINT}, #{img.height,jdbcType=SMALLINT})
            </foreach>
            </script>
            """)
    int insertBatch(@Param("images") List<ProductImage> images);

    @Select("""
            SELECT id, product_id, url, thumb_url, sort, width, height
            FROM ct_product_image
            WHERE product_id = #{productId}
            ORDER BY sort ASC, id ASC
            """)
    List<ProductImage> selectByProductId(@Param("productId") Long productId);

    @Delete("DELETE FROM ct_product_image WHERE product_id = #{productId}")
    int deleteByProductId(@Param("productId") Long productId);
}
