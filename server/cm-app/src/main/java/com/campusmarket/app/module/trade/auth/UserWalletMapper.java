package com.campusmarket.app.module.trade.auth;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 收款钱包读写。
 *
 * <p>授权状态只有 0/1/2 三态，所有推进都带前置状态条件（CAS），
 * 避免「授权回调」与「主动查询」同时到达时互相覆盖。
 */
@Mapper
public interface UserWalletMapper {

    String COLUMNS = """
            id, user_id, openid, transfer_auth_status, out_authorization_no, authorization_id,
            auth_time, last_transfer_no, last_transfer_time, fail_reason, create_time, update_time
            """;

    @Select("SELECT " + COLUMNS + " FROM ct_user_wallet WHERE user_id = #{userId}")
    UserWallet selectByUserId(@Param("userId") Long userId);

    @Select("SELECT " + COLUMNS + " FROM ct_user_wallet WHERE out_authorization_no = #{outAuthorizationNo}")
    UserWallet selectByOutAuthorizationNo(@Param("outAuthorizationNo") String outAuthorizationNo);

    /** 惰性建钱包：并发下靠 uk_user 去重，不抛异常 */
    @Insert("INSERT IGNORE INTO ct_user_wallet (user_id, openid) VALUES (#{userId}, #{openid})")
    int insertIgnore(@Param("userId") Long userId, @Param("openid") String openid);

    @Update("UPDATE ct_user_wallet SET openid = #{openid} WHERE user_id = #{userId}")
    int updateOpenid(@Param("userId") Long userId, @Param("openid") String openid);

    /** 发起授权：置「授权中」并换新授权单号（旧单号立即失效） */
    @Update("""
            UPDATE ct_user_wallet
            SET transfer_auth_status = '1', out_authorization_no = #{outAuthorizationNo},
                authorization_id = NULL, fail_reason = ''
            WHERE user_id = #{userId}
            """)
    int markPending(@Param("userId") Long userId, @Param("outAuthorizationNo") String outAuthorizationNo);

    /** 授权生效：只允许从「授权中」推进，避免迟到的旧回调覆盖新授权 */
    @Update("""
            UPDATE ct_user_wallet
            SET transfer_auth_status = '2', authorization_id = #{authorizationId},
                auth_time = #{now}, fail_reason = ''
            WHERE out_authorization_no = #{outAuthorizationNo} AND transfer_auth_status = '1'
            """)
    int markGranted(@Param("outAuthorizationNo") String outAuthorizationNo,
                    @Param("authorizationId") String authorizationId,
                    @Param("now") LocalDateTime now);

    /** 授权取消/失败：回到未授权 */
    @Update("""
            UPDATE ct_user_wallet
            SET transfer_auth_status = '0', authorization_id = NULL, fail_reason = #{reason}
            WHERE out_authorization_no = #{outAuthorizationNo}
            """)
    int markDenied(@Param("outAuthorizationNo") String outAuthorizationNo,
                   @Param("reason") String reason);

    /** 用户手动重置卡住的「授权中」 */
    @Update("""
            UPDATE ct_user_wallet
            SET transfer_auth_status = '0', authorization_id = NULL, fail_reason = ''
            WHERE user_id = #{userId} AND transfer_auth_status <> '2'
            """)
    int reset(@Param("userId") Long userId);

    /** 免确认转账失败且确认授权已失效时，本地撤销授权状态 */
    @Update("""
            UPDATE ct_user_wallet
            SET transfer_auth_status = '0', authorization_id = NULL, fail_reason = #{reason}
            WHERE user_id = #{userId} AND transfer_auth_status = '2'
            """)
    int revoke(@Param("userId") Long userId, @Param("reason") String reason);

    /** 记录最近一次转账（审计用） */
    @Update("""
            UPDATE ct_user_wallet
            SET last_transfer_no = #{outBillNo}, last_transfer_time = #{now}
            WHERE user_id = #{userId}
            """)
    int touchTransfer(@Param("userId") Long userId,
                      @Param("outBillNo") String outBillNo,
                      @Param("now") LocalDateTime now);
}
