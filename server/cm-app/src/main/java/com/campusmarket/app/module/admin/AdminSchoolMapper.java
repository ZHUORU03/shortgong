package com.campusmarket.app.module.admin;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 管理端学校读写（AD04~AD07）。
 *
 * <p>与 C 端 {@code SchoolMapper} 分开：C 端只读启用校（快路径），
 * 管理端要看全部状态 + 关联计数，查询形态完全不同，分开互不干扰。
 */
@Mapper
public interface AdminSchoolMapper {

    /** 列表（含关联用户/商品数）。管理端 page/offset 分页 */
    @Select("""
            <script>
            SELECT s.id, s.name, s.short_name, s.province, s.city, s.pinyin, s.sort, s.is_hot, s.status,
                   (SELECT COUNT(*) FROM ct_user u WHERE u.school_id = s.id) AS user_count,
                   (SELECT COUNT(*) FROM ct_product p WHERE p.school_id = s.id) AS product_count
            FROM ct_school s
            <where>
              <if test="kw != null and kw != ''"> AND (s.name LIKE CONCAT('%', #{kw}, '%') OR s.pinyin LIKE CONCAT(#{kw}, '%')) </if>
              <if test="status != null"> AND s.status = #{status} </if>
            </where>
            ORDER BY s.sort, s.id
            LIMIT #{fetch} OFFSET #{offset}
            </script>
            """)
    List<SchoolRow> selectPage(@Param("kw") String kw, @Param("status") Integer status,
                               @Param("fetch") int fetch, @Param("offset") int offset);

    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_school
            <where>
              <if test="kw != null and kw != ''"> AND (name LIKE CONCAT('%', #{kw}, '%') OR pinyin LIKE CONCAT(#{kw}, '%')) </if>
              <if test="status != null"> AND status = #{status} </if>
            </where>
            </script>
            """)
    int countPage(@Param("kw") String kw, @Param("status") Integer status);

    /** 该校用户数（删除校验） */
    @Select("SELECT COUNT(*) FROM ct_user WHERE school_id = #{id}")
    int countUsers(@Param("id") Integer id);

    /** 该校商品数（删除校验） */
    @Select("SELECT COUNT(*) FROM ct_product WHERE school_id = #{id}")
    int countProducts(@Param("id") Integer id);

    @Insert("""
            INSERT INTO ct_school (name, short_name, province, city, pinyin, sort, is_hot, status)
            VALUES (#{name}, #{shortName}, #{province}, #{city}, #{pinyin}, #{sort}, #{isHot}, 0)
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(SchoolRow school);

    @Update("""
            <script>
            UPDATE ct_school
            <set>
              <if test="name != null"> name = #{name}, </if>
              <if test="shortName != null"> short_name = #{shortName}, </if>
              <if test="province != null"> province = #{province}, </if>
              <if test="city != null"> city = #{city}, </if>
              <if test="pinyin != null"> pinyin = #{pinyin}, </if>
              <if test="sort != null"> sort = #{sort}, </if>
              <if test="isHot != null"> is_hot = #{isHot}, </if>
              <if test="status != null"> status = #{status}, </if>
              update_time = NOW()
            </set>
            WHERE id = #{id}
            </script>
            """)
    int update(@Param("id") Integer id, @Param("name") String name, @Param("shortName") String shortName,
               @Param("province") String province, @Param("city") String city, @Param("pinyin") String pinyin,
               @Param("sort") Integer sort, @Param("isHot") Integer isHot, @Param("status") Integer status);

    /** 删除（物理删，仅在零关联时允许） */
    @Update("DELETE FROM ct_school WHERE id = #{id}")
    int delete(@Param("id") Integer id);
}
