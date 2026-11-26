package com.campusmarket.app.module.system.category;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CategoryMapper {

    @Select("""
            SELECT id, parent_id, name, icon, sort, status
            FROM ct_category
            WHERE status = 0
            ORDER BY sort, id
            """)
    List<Category> selectAllActive();

    /**
     * 分类是否启用。发布/编辑商品时校验，防止前端传一个已停用的分类 id
     * （停用分类的商品会从分类页消失，但仍在首页，运营会当成 bug 报上来）。
     */
    @Select("SELECT COUNT(*) FROM ct_category WHERE id = #{id} AND status = 0")
    int countActiveById(@Param("id") Integer id);

    /**
     * 该校各分类在售数。一次分组查询打完，避免 N 个分类发 N 次 COUNT。
     *
     * <p>未选校时调用方传 {@code schoolId = null}，直接不查——契约规定未选校时在售数一律为 0。
     */
    @Select("""
            SELECT category_id AS categoryId, COUNT(*) AS cnt
            FROM ct_product
            WHERE school_id = #{schoolId} AND status = 0
            GROUP BY category_id
            """)
    List<CategoryCount> countOnSaleBySchool(@Param("schoolId") Integer schoolId);
}
