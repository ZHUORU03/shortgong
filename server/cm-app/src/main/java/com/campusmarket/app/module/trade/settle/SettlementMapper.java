package com.campusmarket.app.module.trade.settle;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 结算单读写。
 *
 * <p><b>所有状态推进都是 CAS</b>，理由与 {@code OrderMapper} 相同，但这里多一条：
 * 微信侧的转账回调、用户点「刷新」触发的主动查单、定时重试，三个来源会同时到达同一张单，
 * 而转账是**真实出钱**的动作——同一笔钱绝不能被「推进两次」。
 *
 * <p>{@code status <> 3}（已到账）是所有更新语句的公共条件：到账是终态，
 * 任何后续写都不许把它改回「转账中」或「重试中」。
 */
@Mapper
public interface SettlementMapper {

    String COLUMNS = """
            id, order_id, seller_id, total_amount, platform_fee, amount, status,
            transfer_mode, authorization_id,
            out_bill_no, transfer_bill_no, package_info, retry_count, next_retry_time,
            fail_reason, request_time, arrive_time, create_time, update_time
            """;

    @Insert("""
            INSERT INTO ct_settlement
              (order_id, seller_id, total_amount, platform_fee, amount, status, out_bill_no)
            VALUES
              (#{orderId}, #{sellerId}, #{totalAmount}, #{platformFee}, #{amount}, #{status}, #{outBillNo})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Settlement settlement);

    @Select("SELECT " + COLUMNS + " FROM ct_settlement WHERE id = #{id}")
    Settlement selectById(@Param("id") Long id);

    @Select("SELECT " + COLUMNS + " FROM ct_settlement WHERE order_id = #{orderId}")
    Settlement selectByOrderId(@Param("orderId") Long orderId);

    @Select("SELECT " + COLUMNS + " FROM ct_settlement WHERE out_bill_no = #{outBillNo}")
    Settlement selectByOutBillNo(@Param("outBillNo") String outBillNo);

    /** 卖家未到账的结算单数（注销前置校验：待转账/转账中/待确认收款/重试中） */
    @Select("""
            SELECT COUNT(*)
            FROM ct_settlement
            WHERE seller_id = #{uid} AND status IN (0, 1, 2, 4)
            """)
    int countPendingBySeller(@Param("uid") Long uid);

    /**
     * 开始转账：{@code 待转账/重试中 → 转账中}。
     *
     * <p>先 CAS 再调微信，顺序不能反：如果先调微信再改状态，两个并发请求会**各调一次**微信，
     * 而微信对同一 {@code out_bill_no} 的重复请求在非终态时是「刷新」而不是报错，
     * 但从库表看我们无法知道到底发起过几次——出了问题没有任何依据可查。
     */
    @Update("""
            UPDATE ct_settlement
            SET status = 1, request_time = #{now}, next_retry_time = NULL,
                transfer_mode = #{transferMode}, authorization_id = #{authorizationId}
            WHERE id = #{id} AND status IN (0, 4)
            """)
    int casStartTransfer(@Param("id") Long id,
                         @Param("now") LocalDateTime now,
                         @Param("transferMode") String transferMode,
                         @Param("authorizationId") String authorizationId);

    /** 免确认失败回落需确认时，修正审计字段 */
    @Update("""
            UPDATE ct_settlement
            SET transfer_mode = #{transferMode}, authorization_id = #{authorizationId}
            WHERE id = #{id} AND status <> 3
            """)
    int updateTransferMode(@Param("id") Long id,
                           @Param("transferMode") String transferMode,
                           @Param("authorizationId") String authorizationId);

    /**
     * 回写转账结果（非到账场景）：等确认 / 转账中 / 失败。
     *
     * <p>{@code package_info} 用 {@code COALESCE} 保留上一次拿到的值：微信只在
     * {@code WAIT_USER_CONFIRM} 时返回 package，后续查单不返回，
     * 直接覆盖会让用户从列表里点「确认收款」时 package 变 null。
     */
    @Update("""
            UPDATE ct_settlement
            SET status = #{status},
                transfer_bill_no = COALESCE(#{transferBillNo}, transfer_bill_no),
                package_info = COALESCE(#{packageInfo}, package_info),
                fail_reason = #{failReason}
            WHERE id = #{id} AND status <> 3
            """)
    int updateTransferResult(@Param("id") Long id,
                             @Param("status") int status,
                             @Param("transferBillNo") String transferBillNo,
                             @Param("packageInfo") String packageInfo,
                             @Param("failReason") String failReason);

    /** 到账（终态）。影响 0 行说明已到账过，调用方按「幂等」处理，不再发通知 */
    @Update("""
            UPDATE ct_settlement
            SET status = 3, arrive_time = #{arriveTime},
                transfer_bill_no = COALESCE(#{transferBillNo}, transfer_bill_no),
                package_info = NULL, fail_reason = '', next_retry_time = NULL
            WHERE id = #{id} AND status <> 3
            """)
    int casArrived(@Param("id") Long id,
                   @Param("arriveTime") LocalDateTime arriveTime,
                   @Param("transferBillNo") String transferBillNo);

    @Update("""
            UPDATE ct_settlement
            SET status = 4, retry_count = #{retryCount}, next_retry_time = #{nextRetryTime},
                fail_reason = #{failReason}
            WHERE id = #{id} AND status NOT IN (3, 5, 6)
            """)
    int scheduleRetry(@Param("id") Long id,
                      @Param("retryCount") int retryCount,
                      @Param("nextRetryTime") LocalDateTime nextRetryTime,
                      @Param("failReason") String failReason);

    /** 转人工：不再自动重试，等运营处理（后台在档 9，现在只落状态 + 通知卖家） */
    @Update("""
            UPDATE ct_settlement
            SET status = 5, fail_reason = #{failReason}, next_retry_time = NULL
            WHERE id = #{id} AND status NOT IN (3, 5, 6)
            """)
    int casManual(@Param("id") Long id, @Param("failReason") String failReason);

    /**
     * 换单重发：微信侧 24 小时未确认收款会自动关单退款给商户，钱回来了但单子废了。
     *
     * <p>不能复用原 {@code out_bill_no}（微信侧已是终态，再用会报 {@code ORDER_CLOSED}），
     * 所以必须换号；换号后回到「待转账」，由调用方立即重新发起。
     */
    @Update("""
            UPDATE ct_settlement
            SET status = 0, out_bill_no = #{outBillNo}, transfer_bill_no = NULL,
                package_info = NULL, request_time = NULL, fail_reason = #{failReason}
            WHERE id = #{id} AND status = 2
            """)
    int casReissue(@Param("id") Long id,
                   @Param("outBillNo") String outBillNo,
                   @Param("failReason") String failReason);

    /** 到点该重试的（{@code next_retry_time} 已过的重试单） */
    @Select("SELECT " + COLUMNS + " FROM ct_settlement"
            + " WHERE status = 4 AND next_retry_time <= #{now}"
            + " ORDER BY next_retry_time LIMIT #{limit}")
    List<Settlement> selectRetryDue(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /**
     * 卡在「转账中/等确认」且太久没变化的单子：调用方拿去问微信最新状态。
     *
     * <p>没有这张查询，「回调丢了」就等于「钱永远停在待确认」——而回调一定会丢几次。
     */
    @Select("SELECT " + COLUMNS + " FROM ct_settlement"
            + " WHERE status IN (1, 2) AND request_time IS NOT NULL AND request_time < #{before}"
            + " ORDER BY request_time LIMIT #{limit}")
    List<Settlement> selectStale(@Param("before") LocalDateTime before, @Param("limit") int limit);

    /**
     * 我的收入列表（ST01）。待确认收款（{@code status=2}）置顶，其余按时间倒序。
     *
     * <p><b>游标为什么带 {@code pinned} 标记</b>：排序键第一段是「是否待确认」，
     * 这是会被业务改写的值（用户确认后 status 从 2 变 3）。若只用时间做游标，
     * 翻到第二页时刚被置顶的单子会重复出现。带标记后语义是
     * 「我上一行还在置顶段 / 已进入普通段」，两段各按时间推进，不重不漏。
     *
     * <p>{@code ORDER BY (s.status = 2) DESC} 用不上索引，但这是**单个卖家**的账单列表
     * （几十行），全表扫不可能的；用两个 UNION 段换索引得不偿失。
     */
    @Select("""
            <script>
            SELECT s.id AS cursor_id, s.out_bill_no, s.total_amount, s.platform_fee, s.amount,
                   s.status, s.package_info, s.request_time, s.create_time,
                   o.order_no, o.product_title
            FROM ct_settlement s
            JOIN ct_order o ON o.id = s.order_id
            WHERE s.seller_id = #{sellerId}
            <if test="status != null"> AND s.status = #{status} </if>
            <if test="cursorTime != null">
              AND
              <choose>
                <when test="cursorPinned">
                  ( (s.status = 2 AND (s.create_time &lt; #{cursorTime}
                       OR (s.create_time = #{cursorTime} AND s.id &lt; #{cursorId})))
                    OR s.status &lt;&gt; 2 )
                </when>
                <otherwise>
                  ( s.status &lt;&gt; 2 AND (s.create_time &lt; #{cursorTime}
                       OR (s.create_time = #{cursorTime} AND s.id &lt; #{cursorId})) )
                </otherwise>
              </choose>
            </if>
            ORDER BY (s.status = 2) DESC, s.create_time DESC, s.id DESC
            LIMIT #{fetch}
            </script>
            """)
    List<SettlementCardRow> selectPage(@Param("sellerId") Long sellerId,
                                       @Param("status") Integer status,
                                       @Param("cursorTime") LocalDateTime cursorTime,
                                       @Param("cursorId") Long cursorId,
                                       @Param("cursorPinned") boolean cursorPinned,
                                       @Param("fetch") int fetch);

    /**
     * 收入汇总（ST02）。
     *
     * <p>{@code totalArrived} 只算「已到账」，{@code pendingAmount} 算「还在路上」的四种状态
     * （待转账/转账中/待确认/重试中）——**不含转人工与已过期**：那些钱不会自己到账，
     * 算进「待入账」会让卖家以为等着就行。
     */
    @Select("""
            SELECT COALESCE(SUM(CASE WHEN status = 3 THEN amount ELSE 0 END), 0)      AS arrived_amount,
                   COALESCE(SUM(CASE WHEN status IN (0,1,2,4) THEN amount ELSE 0 END), 0) AS pending_amount,
                   COALESCE(SUM(CASE WHEN status = 2 THEN 1 ELSE 0 END), 0)           AS wait_confirm_count,
                   COALESCE(SUM(CASE WHEN status IN (5,6) THEN 1 ELSE 0 END), 0)      AS abnormal_count
            FROM ct_settlement
            WHERE seller_id = #{sellerId}
            """)
    SettlementSummaryRow selectSummary(@Param("sellerId") Long sellerId);
}
