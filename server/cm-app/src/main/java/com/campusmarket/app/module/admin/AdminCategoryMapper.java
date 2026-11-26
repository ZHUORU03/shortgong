package com.campusmarket.app.module.admin;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 管理端分类读写（AD08~AD11）。
 */
@Mapper
public interface AdminCategoryMapper {

    @Select("""
            SELECT c.id, c.parent_id, c.name, c.icon, c.sort, c.status,
                   (SELECT COUNT(*) FROM ct_product p WHERE p.category_id = c.id AND p.status = 0) AS on_sale_count
            FROM ct_category c
            ORDER BY c.sort, c.id
            """)
    List<CategoryRow> selectAll();

    /** 在售商品数（删除校验：有在售只能停用） */
    @Select("SELECT COUNT(*) FROM ct_product WHERE category_id = #{id} AND status = 0")
    int countOnSale(@Param("id") Integer id);

    /** 该分类下商品总数（含历史） */
    @Select("SELECT COUNT(*) FROM ct_product WHERE category_id = #{id}")
    int countProducts(@Param("id") Integer id);

    @Insert("""
            INSERT INTO ct_category (parent_id, name, icon, sort, status)
            VALUES (0, #{name}, #{icon}, #{sort}, 0)
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(CategoryRow category);

    @Update("""
            <script>
            UPDATE ct_category
            <set>
              <if test="name != null"> name = #{name}, </if>
              <if test="icon != null"> icon = #{icon}, </if>
              <if test="sort != null"> sort = #{sort}, </if>
              <if test="status != null"> status = #{status}, </if>
              update_time = NOW()
            </set>
            WHERE id = #{id}
            </script>
            """)
    int update(@Param("id") Integer id, @Param("name") String name, @Param("icon") String icon,
               @Param("sort") Integer sort, @Param("status") Integer status);

    @Update("DELETE FROM ct_category WHERE id = #{id}")
    int delete(@Param("id") Integer id);
}
