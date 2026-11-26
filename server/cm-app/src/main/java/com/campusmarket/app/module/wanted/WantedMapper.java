package com.campusmarket.app.module.wanted;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 求购读写。
 *
 * <p><b>所有状态推进都是 CAS</b>：解决/关闭/重新发布都有「谁操作」的前提，
 * CAS 保证并发下只有一个请求真正改到状态，其余影响 0 行按「已变化」处理。
 *
 * <p>查询强制带 {@code school_id}：求购与商品一样按学校隔离（BR-07），
 * 不存在「先查全库再过滤」的用法。
 */
@Mapper
public interface WantedMapper {

    String COLUMNS = """
            id, school_id, user_id, category_id, title, budget_min, budget_max, cond_level,
            delivery_type, description, contact_phone_cipher, contact_phone_tail,
            contact_wechat, contact_qq, status, expire_time, view_count, contact_count,
            resolve_time, close_reason, create_time, update_time
            """;

    @Insert("""
            INSERT INTO ct_wanted
              (school_id, user_id, category_id, title, budget_min, budget_max, cond_level,
               delivery_type, description, contact_phone_cipher, contact_phone_tail,
               contact_wechat, contact_qq, status, expire_time)
            VALUES
              (#{schoolId}, #{userId}, #{categoryId}, #{title}, #{budgetMin}, #{budgetMax}, #{condLevel},
               #{deliveryType}, #{description}, #{contactPhoneCipher,jdbcType=VARBINARY}, #{contactPhoneTail},
               #{contactWechat}, #{contactQq}, #{status}, #{expireTime})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Wanted wanted);

    @Select("SELECT " + COLUMNS + " FROM ct_wanted WHERE id = #{id}")
    Wanted selectById(@Param("id") Long id);

    /** 详情（W02）：求购 + 分类名 + 发布人昵称/头像，一次 join 取完 */
    @Select("""
            SELECT w.id, w.school_id, w.user_id, w.category_id, w.title, w.description,
                   w.budget_min, w.budget_max, w.cond_level, w.delivery_type, w.status,
                   w.expire_time, w.view_count, w.contact_count, w.contact_wechat, w.contact_qq,
                   w.contact_phone_tail, w.create_time, w.resolve_time, w.close_reason,
                   c.name AS category_name,
                   u.nickname AS publisher_nickname, u.avatar AS publisher_avatar
            FROM ct_wanted w
            JOIN ct_category c ON c.id = w.category_id
            JOIN ct_user u ON u.id = w.user_id
            WHERE w.id = #{id}
            """)
    WantedDetailRow selectDetail(@Param("id") Long id);

    /**
     * 求购广场（W01）。只返回本校「有效」且未过期的求购。
     *
     * <p>游标用 {@code (create_time, id)}：与商品列表一致，同秒多帖靠 id 兜底。
     */
    @Select("""
            <script>
            SELECT w.id, w.title, w.budget_min, w.budget_max, w.cond_level, w.create_time, w.expire_time,
                   w.user_id, w.id AS cursor_id, w.description,
                   c.name AS category_name
            FROM ct_wanted w
            JOIN ct_category c ON c.id = w.category_id
            WHERE w.school_id = #{schoolId}
              AND w.status = 0
              AND w.expire_time &gt; NOW()
              <if test="categoryId != null"> AND w.category_id = #{categoryId} </if>
              <if test="cursorTime != null">
                AND (#{cursorTime} &gt; w.create_time
                     OR (#{cursorTime} = w.create_time AND #{cursorId} &gt; w.id))
              </if>
            ORDER BY w.create_time DESC, w.id DESC
            LIMIT #{fetch}
            </script>
            """)
    List<WantedCardRow> selectFeed(@Param("schoolId") Integer schoolId,
                                   @Param("categoryId") Integer categoryId,
                                   @Param("cursorTime") LocalDateTime cursorTime,
                                   @Param("cursorId") Long cursorId,
                                   @Param("fetch") int fetch);

    /**
     * 我的求购（W08）。含全部状态，按创建时间倒序。
     */
    @Select("""
            <script>
            SELECT w.id, w.title, w.budget_min, w.budget_max, w.cond_level, w.status,
                   w.expire_time, w.create_time, w.id AS cursor_id,
                   c.name AS category_name
            FROM ct_wanted w
            JOIN ct_category c ON c.id = w.category_id
            WHERE w.user_id = #{uid}
              <if test="status != null"> AND w.status = #{status} </if>
              <if test="cursorTime != null">
                AND (#{cursorTime} &gt; w.create_time
                     OR (#{cursorTime} = w.create_time AND #{cursorId} &gt; w.id))
              </if>
            ORDER BY w.create_time DESC, w.id DESC
            LIMIT #{fetch}
            </script>
            """)
    List<WantedCardRow> selectMine(@Param("uid") Long uid,
                                   @Param("status") Integer status,
                                   @Param("cursorTime") LocalDateTime cursorTime,
                                   @Param("cursorId") Long cursorId,
                                   @Param("fetch") int fetch);

    /** 单用户当前有效求购数（发布上限校验） */
    @Select("SELECT COUNT(*) FROM ct_wanted WHERE user_id = #{uid} AND status = 0 AND expire_time > NOW()")
    int countActive(@Param("uid") Long uid);

    /** 标记已解决：有效 → 已解决。仅本人 */
    @Update("""
            UPDATE ct_wanted
            SET status = 1, resolve_time = #{now}
            WHERE id = #{id} AND user_id = #{uid} AND status = 0
            """)
    int casResolve(@Param("id") Long id, @Param("uid") Long uid, @Param("now") LocalDateTime now);

    /** 关闭：有效 → 已关闭。仅本人 */
    @Update("""
            UPDATE ct_wanted
            SET status = 3, close_reason = #{reason}
            WHERE id = #{id} AND user_id = #{uid} AND status = 0
            """)
    int casClose(@Param("id") Long id, @Param("uid") Long uid, @Param("reason") String reason);

    /** 浏览数 +1（详情页旁路） */
    @Update("UPDATE ct_wanted SET view_count = view_count + 1 WHERE id = #{id}")
    int incrementView(@Param("id") Long id);

    /** 联系方式被查看次数 +1（W04 成功后，计入撮合统计） */
    @Update("UPDATE ct_wanted SET contact_count = contact_count + 1 WHERE id = #{id}")
    int incrementContact(@Param("id") Long id);

    /**
     * 本校近 7 天新增有效求购数（W09 角标）。
     */
    @Select("""
            SELECT COUNT(*)
            FROM ct_wanted
            WHERE school_id = #{schoolId} AND status = 0 AND create_time >= #{since}
            """)
    int countWeekNew(@Param("schoolId") Integer schoolId, @Param("since") LocalDateTime since);
}
