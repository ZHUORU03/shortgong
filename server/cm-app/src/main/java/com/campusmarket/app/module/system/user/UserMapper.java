package com.campusmarket.app.module.system.user;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserMapper {

    String COLUMNS = """
            id, openid, unionid, nickname, avatar, school_id, phone_cipher, phone_hash, phone_tail,
            status, alert_enabled, agreement_version, agreement_time, last_login_time, create_time, update_time
            """;

    @Select("SELECT " + COLUMNS + " FROM ct_user WHERE openid = #{openid}")
    User selectByOpenid(@Param("openid") String openid);

    @Select("SELECT " + COLUMNS + " FROM ct_user WHERE id = #{id}")
    User selectById(@Param("id") Long id);

    /** v1.3 真用户门槛：只查手机号绑定状态（轻量，发布/下单热路径用） */
    @Select("SELECT phone_hash FROM ct_user WHERE id = #{id}")
    String selectPhoneHash(@Param("id") Long id);

    /**
     * 首登建号。<b>不带 phone_*</b>：手机号是后续可选动作，建号时不该出现空串占位
     * （{@code uk_phone_hash} 是唯一索引，空串会导致第二个用户撞键）。
     */
    @Insert("""
            INSERT INTO ct_user (openid, unionid, nickname, avatar, status, alert_enabled,
                                 agreement_version, agreement_time, last_login_time)
            VALUES (#{openid}, #{unionid}, #{nickname}, #{avatar}, 0, 1,
                    #{agreementVersion}, #{agreementTime}, #{lastLoginTime})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(User user);

    @Update("UPDATE ct_user SET last_login_time = NOW() WHERE id = #{uid}")
    int touchLogin(@Param("uid") Long uid);

    /** 协议留痕：版本号 + 时间一起写，只留一处代码（登录与 POST /user/agreement 共用） */
    @Update("UPDATE ct_user SET agreement_version = #{version}, agreement_time = NOW() WHERE id = #{uid}")
    int updateAgreement(@Param("uid") Long uid, @Param("version") String version);

    /** 仅更新昵称：首登自动生成/空昵称补齐用，不碰头像与其他资料 */
    @Update("UPDATE ct_user SET nickname = #{nickname} WHERE id = #{uid}")
    int updateNickname(@Param("uid") Long uid, @Param("nickname") String nickname);

    @Update("UPDATE ct_user SET school_id = #{schoolId} WHERE id = #{uid}")
    int updateSchool(@Param("uid") Long uid, @Param("schoolId") Integer schoolId);

    @Update("""
            UPDATE ct_user
            SET nickname = #{nickname}, avatar = #{avatar}
            WHERE id = #{uid}
            """)
    int updateProfile(@Param("uid") Long uid,
                      @Param("nickname") String nickname,
                      @Param("avatar") String avatar);

    @Update("UPDATE ct_user SET alert_enabled = #{enabled} WHERE id = #{uid}")
    int updateAlertEnabled(@Param("uid") Long uid, @Param("enabled") int enabled);

    /** 按手机号哈希查用户（绑定前查重：该手机号是否已绑到别的账号） */
    @Select("SELECT " + COLUMNS + " FROM ct_user WHERE phone_hash = #{phoneHash} LIMIT 1")
    User selectByPhoneHash(@Param("phoneHash") String phoneHash);

    /**
     * 绑定手机号。三字段一起写：密文 + 哈希 + 后 4 位。
     * {@code uk_phone_hash} 唯一索引兜底——并发两个请求绑同一手机号时，落败方抛 1062。
     */
    @Update("""
            UPDATE ct_user
            SET phone_cipher = #{phoneCipher}, phone_hash = #{phoneHash}, phone_tail = #{phoneTail}
            WHERE id = #{uid}
            """)
    int bindPhone(@Param("uid") Long uid,
                  @Param("phoneCipher") byte[] phoneCipher,
                  @Param("phoneHash") String phoneHash,
                  @Param("phoneTail") String phoneTail);

    /**
     * 已完成卖出单数（{@code trade_status=3}）。**不冗余存用户表**——冗余字段要跟订单状态机
     * 保持一致，是所有数据不一致 bug 的温床，而这个计数只在详情页展示。
     */
    @Select("SELECT COUNT(*) FROM ct_order WHERE seller_id = #{uid} AND trade_status = 3")
    long countSold(@Param("uid") Long uid);

    /**
     * 注销账号（API-A08）：openid 改写释放唯一键，个人信息脱敏，状态置 2。
     *
     * <p>只动用户行，商品/订单/结算行一律保留（法定留存，且对方历史订单要能正常展示）。
     * {@code phone_*} 置 NULL 而不是空串——{@code uk_phone_hash} 是唯一索引，空串会让
     * 第二个注销用户撞键。
     */
    @Update("""
            UPDATE ct_user
            SET openid = #{openid},
                nickname = '已注销用户',
                avatar = '',
                phone_cipher = NULL,
                phone_hash = NULL,
                phone_tail = NULL,
                status = 2
            WHERE id = #{uid}
            """)
    int anonymize(@Param("uid") Long uid, @Param("openid") String openid);

    /**
     * 进行中的订单数（{@code trade_status in 0,1,2,5}），切校提示用（FR-105）。
     *
     * <p>写成两个子查询相加而不是 {@code WHERE buyer_id=? OR seller_id=?}：OR 会让
     * {@code idx_buyer_*} 与 {@code idx_seller_*} 都用不上，退化成全表扫描。
     * 两个子查询各走各的索引。
     *
     * <p>临时归属本类：订单模块落地后迁到 OrderMapper，届时本方法删除。
     */
    @Select("""
            SELECT (SELECT COUNT(*) FROM ct_order
                     WHERE buyer_id = #{uid} AND trade_status IN (0, 1, 2, 5))
                 + (SELECT COUNT(*) FROM ct_order
                     WHERE seller_id = #{uid} AND trade_status IN (0, 1, 2, 5))
            """)
    long countActiveOrders(@Param("uid") Long uid);
}
