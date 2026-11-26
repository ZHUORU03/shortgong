package com.campusmarket.app.module.admin;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 后台操作日志（FR-710）：所有管理端写操作必须留痕（操作前后的 JSON 快照 + IP + UA）。
 *
 * <p>写失败**不阻断**业务动作（钱已退、商品已下架，日志失败回滚反而造成状态不一致），
 * 但必须 ERROR 告警——审计缺失是合规事故。
 */
@Mapper
public interface AdminLogMapper {

    @Insert("""
            INSERT INTO ct_admin_log (admin_id, action, target_type, target_id, before_json, after_json, ip, ua)
            VALUES (#{adminId}, #{action}, #{targetType}, #{targetId},
                    #{beforeJson, javaType=String, jdbcType=OTHER}, #{afterJson, javaType=String, jdbcType=OTHER},
                    #{ip}, #{ua})
            """)
    int insert(@Param("adminId") Integer adminId,
               @Param("action") String action,
               @Param("targetType") String targetType,
               @Param("targetId") Long targetId,
               @Param("beforeJson") String beforeJson,
               @Param("afterJson") String afterJson,
               @Param("ip") String ip,
               @Param("ua") String ua);

    /** 日志检索（AD36）：条件都可选，管理端 page/offset 分页 */
    @Select("""
            <script>
            SELECT id, admin_id, action, target_type, target_id, before_json, after_json, ip, ua, create_time
            FROM ct_admin_log
            <where>
              <if test="adminId != null"> AND admin_id = #{adminId} </if>
              <if test="action != null and action != ''"> AND action = #{action} </if>
              <if test="targetType != null and targetType != ''"> AND target_type = #{targetType} </if>
              <if test="beginTime != null"> AND create_time &gt;= #{beginTime} </if>
              <if test="endTime != null"> AND create_time &lt; #{endTime} </if>
            </where>
            ORDER BY id DESC
            LIMIT #{fetch} OFFSET #{offset}
            </script>
            """)
    List<AdminLogRow> selectPage(@Param("adminId") Integer adminId,
                                 @Param("action") String action,
                                 @Param("targetType") String targetType,
                                 @Param("beginTime") LocalDateTime beginTime,
                                 @Param("endTime") LocalDateTime endTime,
                                 @Param("fetch") int fetch,
                                 @Param("offset") int offset);

    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_admin_log
            <where>
              <if test="adminId != null"> AND admin_id = #{adminId} </if>
              <if test="action != null and action != ''"> AND action = #{action} </if>
              <if test="targetType != null and targetType != ''"> AND target_type = #{targetType} </if>
              <if test="beginTime != null"> AND create_time &gt;= #{beginTime} </if>
              <if test="endTime != null"> AND create_time &lt; #{endTime} </if>
            </where>
            </script>
            """)
    int countPage(@Param("adminId") Integer adminId,
                  @Param("action") String action,
                  @Param("targetType") String targetType,
                  @Param("beginTime") LocalDateTime beginTime,
                  @Param("endTime") LocalDateTime endTime);
}
