package com.campusmarket.app.module.trade.refund;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 退款单读写。
 *
 * <p><b>所有状态推进都是 CAS</b>，理由与 {@code OrderMapper}/{@code SettlementMapper} 相同，
 * 且退款多一个来源：微信退款回调、卖家同意、买家撤回、超时自动同意、客服仲裁，
 * 五个来源可能同时到达同一张单。退款是**真实出钱**的动作，绝不能重复推进。
 *
 * <p>{@code uk_order_active}（{@code order_id, active_flag}）保证一单同时只有一笔处理中退款：
 * {@code active_flag} 是生成列，处理中状态（0/1/2）时值为 1，终态为 NULL（不占位）。
 */
@Mapper
public interface RefundMapper {

    String COLUMNS = """
            id, refund_no, order_id, buyer_id, seller_id, amount, reason_type, reason, evidence,
            status, reject_reason, arbitrate_by, arbitrate_remark, arbitrate_time,
            wx_refund_id, refund_time, expire_time, create_time, update_time
            """;

    @Insert("""
            INSERT INTO ct_refund
              (refund_no, order_id, buyer_id, seller_id, amount, reason_type, reason, evidence,
               status, expire_time)
            VALUES
              (#{refundNo}, #{orderId}, #{buyerId}, #{sellerId}, #{amount}, #{reasonType}, #{reason}, #{evidence},
               #{status}, #{expireTime})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Refund refund);

    @Select("SELECT " + COLUMNS + " FROM ct_refund WHERE refund_no = #{refundNo}")
    Refund selectByRefundNo(@Param("refundNo") String refundNo);

    /** 订单最近一笔退款单（R02 详情用；一单历史可能有多笔，取最新） */
    @Select("SELECT " + COLUMNS + " FROM ct_refund WHERE order_id = #{orderId} ORDER BY id DESC LIMIT 1")
    Refund selectLatestByOrderId(@Param("orderId") Long orderId);

    /**
     * 卖家同意退款：{@code 待卖家处理 → 退款中}。
     *
     * <p>{@code AND status = 0} 是关键：只有「等卖家处理」这一态卖家能同意，
     * 已转仲裁（客服接管）的不能由卖家自行同意，否则绕过仲裁。
     */
    @Update("""
            UPDATE ct_refund
            SET status = 2
            WHERE id = #{id} AND status = 0
            """)
    int casAgree(@Param("id") Long id);

    /**
     * 卖家拒绝退款：{@code 待卖家处理 → 待仲裁}。
     *
     * <p>拒绝不直接终结退款，而是转给客服仲裁（FR-413「拒绝后转客服仲裁」）——
     * 买家有异议却不让卖家单方面定生死，否则卖家「货也收了、钱也不退」无成本。
     */
    @Update("""
            UPDATE ct_refund
            SET status = 1, reject_reason = #{rejectReason}
            WHERE id = #{id} AND status = 0
            """)
    int casReject(@Param("id") Long id, @Param("rejectReason") String rejectReason);

    /**
     * 买家撤回：{@code 待卖家处理 / 待仲裁 → 已撤回}。
     *
     * <p>已进入「退款中」（钱在退了）不能撤回——那时钱已经在路上，撤回没有任何意义。
     */
    @Update("""
            UPDATE ct_refund
            SET status = 5
            WHERE id = #{id} AND status IN (0, 1)
            """)
    int casWithdraw(@Param("id") Long id);

    /**
     * 退款到账：{@code 退款中 → 已退款}，落微信退款单号与到账时间。
     *
     * <p>影响 0 行说明已到账过或状态不对，调用方按幂等处理（不再发通知）。
     */
    @Update("""
            UPDATE ct_refund
            SET status = 3, wx_refund_id = #{wxRefundId}, refund_time = #{refundTime}
            WHERE id = #{id} AND status = 2
            """)
    int casRefunded(@Param("id") Long id,
                    @Param("wxRefundId") String wxRefundId,
                    @Param("refundTime") LocalDateTime refundTime);

    /**
     * 退款发起失败（微信侧拒绝）：退款中 → 待仲裁。
     *
     * <p>微信退款失败可能是余额不足、参数错等，退回仲裁让客服介入，
     * 而不是把「钱没退出去」的状态挂在「退款中」里假装在处理。
     */
    @Update("""
            UPDATE ct_refund
            SET status = 1, reject_reason = #{reason}
            WHERE id = #{id} AND status = 2
            """)
    int casBackToArbitrate(@Param("id") Long id, @Param("reason") String reason);

    /**
     * 到点应自动同意的退款单（{@code status=0} 且 {@code expire_time} 已过）。
     *
     * <p>卖家 48 小时不处理退款，视为默认同意——否则买家能一直被拖在「待卖家处理」。
     */
    @Select("SELECT " + COLUMNS + " FROM ct_refund"
            + " WHERE status = 0 AND expire_time <= #{now}"
            + " ORDER BY expire_time LIMIT #{limit}")
    List<Refund> selectDueAutoAgree(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /**
     * 退款中超时未到账的退款单（兜底对账用）。
     *
     * <p>「超时」以 {@code update_time} 为准：发起出账/回调落库/人工干预都会刷新它，
     * 比只用 {@code create_time} 更贴近「最近一次微信侧动静」的时刻。
     *
     * <p>写法对齐 {@link #selectDueAutoAgree}：裸 SQL（无 {@code <script>}），比较符用裸 {@code <}。
     */
    @Select("SELECT " + COLUMNS + " FROM ct_refund"
            + " WHERE status = 2 AND update_time < #{threshold}"
            + " ORDER BY update_time LIMIT #{limit}")
    List<Refund> selectStaleRefunding(@Param("threshold") LocalDateTime threshold, @Param("limit") int limit);

    /**
     * 兜底对账专用到账 CAS：除 {@code status=2} 外额外要求 {@code update_time} 未变。
     *
     * <p>乐观锁语义：扫描读到快照后，若有人（人工/回调）动过这张单，
     * 本轮查询推进自动让位，避免用旧查询结果覆盖新事实。真实回调走 {@link #casRefunded}。
     */
    @Update("""
            UPDATE ct_refund
            SET status = 3, wx_refund_id = #{wxRefundId}, refund_time = #{refundTime}
            WHERE id = #{id} AND status = 2 AND update_time = #{updateTime}
            """)
    int casRefundedIfStale(@Param("id") Long id,
                           @Param("wxRefundId") String wxRefundId,
                           @Param("refundTime") LocalDateTime refundTime,
                           @Param("updateTime") LocalDateTime updateTime);

    /**
     * 仲裁备注回写（不带状态机）：仲裁驳回时补写仲裁三件套
     * （状态 CAS 由 {@link #casRefundRejected} 负责，操作人由本语句落 {@code arbitrate_by}）。
     */
    @Update("""
            UPDATE ct_refund
            SET arbitrate_remark = #{remark},
                arbitrate_time = NOW(),
                arbitrate_by = #{adminId}
            WHERE refund_no = #{refundNo}
            """)
    int markArbitrateByRefundNo(@Param("refundNo") String refundNo,
                                @Param("adminId") Long adminId,
                                @Param("remark") String remark);

    /**
     * 管理端仲裁支持买家：当前态(1 待仲裁，兜底 0)→ 退款中(2)，同一条 SQL 写仲裁三件套
     * （备注/时间/操作人 {@code arbitrate_by}）。
     *
     * <p>与卖家同意 {@link #casAgree} 的差异：进仲裁的单已脱离卖家控制，
     * 状态推进与仲裁记录必须同语句落库（否则出账失败降级时仲裁记录缺失）。
     */
    @Update("""
            UPDATE ct_refund
            SET status = 2,
                arbitrate_remark = #{remark},
                arbitrate_time = NOW(),
                arbitrate_by = #{adminId}
            WHERE id = #{id} AND status = #{from}
            """)
    int casAgreeByAdmin(@Param("id") Long id, @Param("from") int from,
                        @Param("adminId") Long adminId, @Param("remark") String remark);

    /** 管理端仲裁驳回 CAS：待仲裁(1) → 已驳回(4)（订单回写由 Service 在同一事务内做） */
    @Update("""
            UPDATE ct_refund
            SET status = 4
            WHERE id = #{id} AND status = 1
            """)
    int casRefundRejected(@Param("id") Long id);

    /** 某用户当前进行中的退款单数（注销校验：有处理中退款不能注销） */
    @Select("""
            SELECT COUNT(*)
            FROM ct_refund
            WHERE (buyer_id = #{uid} OR seller_id = #{uid}) AND status IN (0, 1, 2)
            """)
    int countActiveByUser(@Param("uid") Long uid);
}
