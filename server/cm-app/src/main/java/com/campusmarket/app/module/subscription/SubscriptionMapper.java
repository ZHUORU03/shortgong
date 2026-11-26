package com.campusmarket.app.module.subscription;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 订阅读写。
 *
 * <p><b>幂等靠 1062 不靠先查后插</b>（与下单域同款纪律）：
 *   · 分类订阅由 {@code uk_user_type_target(user_id,type,target_id)} 兜重复；
 *   · 关键词订阅由 {@code uk_user_type_keyword(user_id,type,keyword)} 兜重复（V4 新增）。
 *   两个唯一索引各自覆盖一类，重复 INSERT 报 1062，捕到后查既有行返回。
 */
@Mapper
public interface SubscriptionMapper {

    @Insert("""
            INSERT INTO ct_subscription (user_id, type, target_id, keyword, school_id, enabled)
            VALUES (#{userId}, #{type}, #{targetId}, #{keyword}, #{schoolId}, 1)
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Subscription subscription);

    /** 分类订阅重复：按 (user_id, type, target_id) 查既有行 */
    @Select("""
            SELECT id, user_id, type, target_id, keyword, school_id, enabled, create_time, update_time
            FROM ct_subscription
            WHERE user_id = #{userId} AND type = #{type} AND target_id = #{targetId}
            LIMIT 1
            """)
    Subscription selectByTarget(@Param("userId") Long userId,
                                @Param("type") int type,
                                @Param("targetId") Long targetId);

    /** 关键词订阅重复：按 (user_id, type, keyword) 查既有行 */
    @Select("""
            SELECT id, user_id, type, target_id, keyword, school_id, enabled, create_time, update_time
            FROM ct_subscription
            WHERE user_id = #{userId} AND type = #{type} AND keyword = #{keyword}
            LIMIT 1
            """)
    Subscription selectByKeyword(@Param("userId") Long userId,
                                 @Param("type") int type,
                                 @Param("keyword") String keyword);

    /**
     * 订阅列表（M05）。只返回关键词(1)/分类(2)；分类 join 取名称。
     * 按创建时间倒序，全量返回（两类各 ≤10，无需分页）。
     */
    @Select("""
            SELECT s.id, s.type, s.target_id, s.keyword, s.school_id,
                   c.name AS category_name
            FROM ct_subscription s
            LEFT JOIN ct_category c ON c.id = s.target_id
            WHERE s.user_id = #{userId} AND s.type IN (1, 2)
            ORDER BY s.create_time DESC, s.id DESC
            """)
    List<SubscriptionRow> selectList(@Param("userId") Long userId);

    /** 某类型订阅数（上限校验，只数关键词/分类两类） */
    @Select("SELECT COUNT(*) FROM ct_subscription WHERE user_id = #{userId} AND type = #{type}")
    int countByType(@Param("userId") Long userId, @Param("type") int type);

    /** 删除订阅（M07）。带 user_id 校验，返回受影响行数（0 = 不存在或非本人）。 */
    @Delete("""
            DELETE FROM ct_subscription
            WHERE id = #{id} AND user_id = #{userId} AND type IN (1, 2)
            """)
    int deleteById(@Param("id") Long id, @Param("userId") Long userId);
}
