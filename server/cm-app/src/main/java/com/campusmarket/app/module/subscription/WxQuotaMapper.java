package com.campusmarket.app.module.subscription;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * {@code ct_wx_quota} 读写：微信一次性订阅消息额度。
 *
 * <p>一次性订阅的语义：用户每在微信弹窗点一次「允许」，额度 +1；每次发送成功 -1。
 * 「用户点了允许」只有客户端知道，所以额度由前端在授权成功后上报（M09）。
 */
@Mapper
public interface WxQuotaMapper {

    /**
     * 额度上报（M09）：{@code remain_cnt + 1}。
     *
     * <p>用 {@code ON DUPLICATE KEY UPDATE} 原子 upsert，避免先查后插的竞态
     * （同款纪律见订阅/下单域）。首次上报插入一行 cnt=1，重复上报累加。
     */
    @Insert("""
            INSERT INTO ct_wx_quota (user_id, template_key, remain_cnt, last_auth_time)
            VALUES (#{userId}, #{templateKey}, 1, NOW())
            ON DUPLICATE KEY UPDATE
              remain_cnt = remain_cnt + 1,
              last_auth_time = NOW()
            """)
    int reportQuota(@Param("userId") Long userId, @Param("templateKey") String templateKey);

    /** 查某模板剩余额度（推送任务用；当前档只写不消费） */
    @Select("""
            SELECT remain_cnt FROM ct_wx_quota
            WHERE user_id = #{userId} AND template_key = #{templateKey}
            LIMIT 1
            """)
    Integer selectRemain(@Param("userId") Long userId, @Param("templateKey") String templateKey);
}
