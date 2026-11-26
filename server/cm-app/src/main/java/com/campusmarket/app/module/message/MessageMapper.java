package com.campusmarket.app.module.message;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 站内消息读写。
 *
 * <p>写入入口在档 4 已统一（支付成功/订单相关通知），本档补齐读取、已读、未读数。
 *
 * <p><b>失败不阻断主流程</b>：消息只是触达手段，钱已经付了、订单状态已经推进了，
 * 因为一条消息写失败就把支付回滚，等于用次要功能否决主要功能。调用方负责 try-catch。
 */
@Mapper
public interface MessageMapper {

    /** {@code ct_message.type}：1交易 2系统 3提醒 */
    int TYPE_TRADE = 1;
    int TYPE_SYSTEM = 2;
    int TYPE_ALERT = 3;

    @Insert("""
            INSERT INTO ct_message (user_id, type, title, content, biz_type, biz_id)
            VALUES (#{userId}, #{type}, #{title}, #{content}, #{bizType}, #{bizId})
            """)
    int insert(@Param("userId") Long userId,
               @Param("type") int type,
               @Param("title") String title,
               @Param("content") String content,
               @Param("bizType") String bizType,
               @Param("bizId") Long bizId);

    default int trade(Long userId, String title, String content, String bizType, Long bizId) {
        return insert(userId, TYPE_TRADE, title, content, bizType, bizId);
    }

    /** 消息列表（M01）。游标 {@code (create_time, id)}，type 为空查全部。 */
    @Select("""
            <script>
            SELECT id, type, title, content, biz_type, biz_id, is_read, create_time
            FROM ct_message
            WHERE user_id = #{uid}
              <if test="type != null"> AND type = #{type} </if>
              <if test="cursorTime != null">
                AND (#{cursorTime} &gt; create_time
                     OR (#{cursorTime} = create_time AND #{cursorId} &gt; id))
              </if>
            ORDER BY create_time DESC, id DESC
            LIMIT #{fetch}
            </script>
            """)
    List<MessageRow> selectPage(@Param("uid") Long uid,
                                @Param("type") Integer type,
                                @Param("cursorTime") LocalDateTime cursorTime,
                                @Param("cursorId") Long cursorId,
                                @Param("fetch") int fetch);

    /** 未读总数（M02）。 */
    @Select("SELECT COUNT(*) FROM ct_message WHERE user_id = #{uid} AND is_read = 0")
    int countUnread(@Param("uid") Long uid);

    /** 各类型未读数（M02 byType）。返回 [{type, cnt}]。 */
    @Select("""
            SELECT type, COUNT(*) AS cnt
            FROM ct_message
            WHERE user_id = #{uid} AND is_read = 0
            GROUP BY type
            """)
    List<UnreadByTypeRow> countUnreadByType(@Param("uid") Long uid);

    /** 单条已读（M03）。CAS 只改未读的行，返回受影响行数（0 表示不存在或已读）。 */
    @Update("""
            UPDATE ct_message
            SET is_read = 1, read_time = NOW()
            WHERE id = #{id} AND user_id = #{uid} AND is_read = 0
            """)
    int markRead(@Param("id") Long id, @Param("uid") Long uid);

    /** 全部已读（M04）。type 为空改全部类型。 */
    @Update("""
            <script>
            UPDATE ct_message
            SET is_read = 1, read_time = NOW()
            WHERE user_id = #{uid} AND is_read = 0
              <if test="type != null"> AND type = #{type} </if>
            </script>
            """)
    int markAllRead(@Param("uid") Long uid, @Param("type") Integer type);

    /** 校验消息归属（M03 用：区分「不存在」与「别人的消息」，避免泄露存在性）。 */
    @Select("SELECT id FROM ct_message WHERE id = #{id} AND user_id = #{uid} LIMIT 1")
    Long selectOwnedId(@Param("id") Long id, @Param("uid") Long uid);
}
