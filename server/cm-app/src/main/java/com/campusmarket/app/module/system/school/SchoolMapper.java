package com.campusmarket.app.module.system.school;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SchoolMapper {

    /**
     * 全部启用学校。<b>不做分页、不做关键字下推</b>：全国高校量级是 3000 行，
     * 一次全量读进内存再分组/过滤，比让 SQL 处理 "拼音首字母" 这种展示逻辑更简单，
     * 也省掉了一个容易写错的 LIKE 拼接。
     */
    @Select("""
            SELECT id, name, short_name, province, city, pinyin, sort, is_hot, status
            FROM ct_school
            WHERE status = 0
            ORDER BY pinyin, sort, id
            """)
    List<School> selectAllActive();

    /** 切校、详情、订单校验都会用到；停用的学校也要能查到（好给出 1201 而不是 1004） */
    @Select("""
            SELECT id, name, short_name, province, city, pinyin, sort, is_hot, status
            FROM ct_school
            WHERE id = #{id}
            """)
    School selectById(@Param("id") Integer id);

    /**
     * 该校在售商品数（详情页「该校在售 N 件」）。
     *
     * <p>走 {@code idx_school_status_rank} 的 (school_id, status) 前缀，不需要额外加索引。
     * 数据量大时可以换成 {@code ct_school.on_sale_count} 冗余列 + 定时刷新，现在没必要。
     */
    @Select("SELECT COUNT(*) FROM ct_product WHERE school_id = #{schoolId} AND status = 0")
    long countOnSale(@Param("schoolId") Integer schoolId);
}
