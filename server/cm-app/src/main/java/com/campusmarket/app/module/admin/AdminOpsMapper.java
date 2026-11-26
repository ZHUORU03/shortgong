package com.campusmarket.app.module.admin;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 管理端业务域读写（AD12~AD31、AD34~AD35）。
 *
 * <p><b>数据范围在 SQL 里拼</b>：{@code schoolId != null} 时（校级管理员）自动追加过滤，
 * 全平台管理员传 null。不允许 Service 层二次过滤——口径只留一处。
 */
@Mapper
public interface AdminOpsMapper {

    // ---------------------------------------------------------------- 商品 AD12~AD17

    @Select("""
            <script>
            SELECT p.id, p.school_id, p.category_id, p.title, p.price, p.cond_level, p.cover_url,
                   p.status, p.status_reason, p.view_count, p.favorite_count, p.create_time,
                   u.nickname AS seller_nickname,
                   c.name AS category_name,
                   s.name AS school_name
            FROM ct_product p
            JOIN ct_user u ON u.id = p.seller_id
            LEFT JOIN ct_category c ON c.id = p.category_id
            LEFT JOIN ct_school s ON s.id = p.school_id
            <where>
              <if test="schoolId != null"> AND p.school_id = #{schoolId} </if>
              <if test="categoryId != null"> AND p.category_id = #{categoryId} </if>
              <if test="status != null"> AND p.status = #{status} </if>
              <if test="kw != null and kw != ''"> AND p.title LIKE CONCAT('%', #{kw}, '%') </if>
              <if test="sellerId != null"> AND p.seller_id = #{sellerId} </if>
            </where>
            ORDER BY p.create_time DESC, p.id DESC
            LIMIT #{fetch} OFFSET #{offset}
            </script>
            """)
    List<Map<String, Object>> selectProducts(@Param("schoolId") Integer schoolId,
                                             @Param("categoryId") Integer categoryId,
                                             @Param("status") Integer status,
                                             @Param("kw") String kw,
                                             @Param("sellerId") Long sellerId,
                                             @Param("fetch") int fetch,
                                             @Param("offset") int offset);

    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_product p
            <where>
              <if test="schoolId != null"> AND p.school_id = #{schoolId} </if>
              <if test="categoryId != null"> AND p.category_id = #{categoryId} </if>
              <if test="status != null"> AND p.status = #{status} </if>
              <if test="kw != null and kw != ''"> AND p.title LIKE CONCAT('%', #{kw}, '%') </if>
              <if test="sellerId != null"> AND p.seller_id = #{sellerId} </if>
            </where>
            </script>
            """)
    int countProducts(@Param("schoolId") Integer schoolId, @Param("categoryId") Integer categoryId,
                      @Param("status") Integer status, @Param("kw") String kw,
                      @Param("sellerId") Long sellerId);

    @Select("""
            SELECT p.id, p.school_id, p.category_id, p.title, p.description, p.price, p.orig_price,
                   p.cond_level, p.delivery_type, p.meet_place, p.status, p.status_reason,
                   p.view_count, p.favorite_count, p.create_time,
                   u.nickname AS seller_nickname, c.name AS category_name, s.name AS school_name
            FROM ct_product p
            JOIN ct_user u ON u.id = p.seller_id
            LEFT JOIN ct_category c ON c.id = p.category_id
            LEFT JOIN ct_school s ON s.id = p.school_id
            WHERE p.id = #{id}
            """)
    Map<String, Object> selectProductDetail(@Param("id") Long id);

    @Select("SELECT url FROM ct_product_image WHERE product_id = #{id} ORDER BY sort")
    List<String> selectProductImages(@Param("id") Long id);

    /** 审核/强下架/恢复：CAS 防并发（两个管理员同时操作） */
    @Update("""
            UPDATE ct_product
            SET status = #{to}, status_reason = #{reason}
            WHERE id = #{id} AND status = #{from}
            """)
    int casProductStatus(@Param("id") Long id, @Param("from") int from, @Param("to") int to,
                         @Param("reason") String reason);

    // ---------------------------------------------------------------- 订单 AD18~AD20

    @Select("""
            <script>
            SELECT o.id, o.order_no, o.school_id, o.product_id, o.product_title, o.total_amount,
                   o.platform_fee, o.settle_amount, o.trade_status, o.pay_status, o.create_time,
                   bu.nickname AS buyer_nickname, se.nickname AS seller_nickname,
                   s.name AS school_name
            FROM ct_order o
            JOIN ct_user bu ON bu.id = o.buyer_id
            JOIN ct_user se ON se.id = o.seller_id
            LEFT JOIN ct_school s ON s.id = o.school_id
            <where>
              <if test="schoolId != null"> AND o.school_id = #{schoolId} </if>
              <if test="orderNo != null and orderNo != ''"> AND o.order_no = #{orderNo} </if>
              <if test="status != null"> AND o.trade_status = #{status} </if>
              <if test="buyerId != null"> AND o.buyer_id = #{buyerId} </if>
              <if test="sellerId != null"> AND o.seller_id = #{sellerId} </if>
              <if test="beginTime != null"> AND o.create_time &gt;= #{beginTime} </if>
              <if test="endTime != null"> AND o.create_time &lt; #{endTime} </if>
            </where>
            ORDER BY o.create_time DESC, o.id DESC
            LIMIT #{fetch} OFFSET #{offset}
            </script>
            """)
    List<Map<String, Object>> selectOrders(@Param("schoolId") Integer schoolId,
                                           @Param("orderNo") String orderNo,
                                           @Param("status") Integer status,
                                           @Param("buyerId") Long buyerId,
                                           @Param("sellerId") Long sellerId,
                                           @Param("beginTime") LocalDateTime beginTime,
                                           @Param("endTime") LocalDateTime endTime,
                                           @Param("fetch") int fetch,
                                           @Param("offset") int offset);

    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_order o
            <where>
              <if test="schoolId != null"> AND o.school_id = #{schoolId} </if>
              <if test="orderNo != null and orderNo != ''"> AND o.order_no = #{orderNo} </if>
              <if test="status != null"> AND o.trade_status = #{status} </if>
              <if test="buyerId != null"> AND o.buyer_id = #{buyerId} </if>
              <if test="sellerId != null"> AND o.seller_id = #{sellerId} </if>
              <if test="beginTime != null"> AND o.create_time &gt;= #{beginTime} </if>
              <if test="endTime != null"> AND o.create_time &lt; #{endTime} </if>
            </where>
            </script>
            """)
    int countOrders(@Param("schoolId") Integer schoolId, @Param("orderNo") String orderNo,
                    @Param("status") Integer status, @Param("buyerId") Long buyerId,
                    @Param("sellerId") Long sellerId,
                    @Param("beginTime") LocalDateTime beginTime, @Param("endTime") LocalDateTime endTime);

    /** 标记异常单：写 close_reason 复用（不影响状态机） */
    @Update("UPDATE ct_order SET status_reason = #{remark} WHERE order_no = #{orderNo}")
    int remarkOrder(@Param("orderNo") String orderNo, @Param("remark") String remark);

    // ---------------------------------------------------------------- 退款 AD22~AD25

    @Select("""
            <script>
            SELECT r.id, r.refund_no, r.order_id, r.status, r.reason_type, r.reason, r.reject_reason,
                   r.amount, r.create_time, r.expire_time, r.refund_time,
                   r.arbitrate_remark, r.arbitrate_time,
                   o.order_no, o.product_title,
                   s.name AS school_name
            FROM ct_refund r
            JOIN ct_order o ON o.id = r.order_id
            LEFT JOIN ct_school s ON s.id = o.school_id
            <where>
              <if test="schoolId != null"> AND o.school_id = #{schoolId} </if>
              <if test="status != null"> AND r.status = #{status} </if>
            </where>
            ORDER BY r.create_time DESC, r.id DESC
            LIMIT #{fetch} OFFSET #{offset}
            </script>
            """)
    List<Map<String, Object>> selectRefunds(@Param("schoolId") Integer schoolId,
                                            @Param("status") Integer status,
                                            @Param("fetch") int fetch,
                                            @Param("offset") int offset);

    /** school_id 经 ct_order join 过滤（与 selectRefunds 同口径）；ct_school 仅取列名不参与过滤故不 join */
    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_refund r
            JOIN ct_order o ON o.id = r.order_id
            <where>
              <if test="schoolId != null"> AND o.school_id = #{schoolId} </if>
              <if test="status != null"> AND r.status = #{status} </if>
            </where>
            </script>
            """)
    int countRefunds(@Param("schoolId") Integer schoolId, @Param("status") Integer status);

    @Select("""
            SELECT r.id, r.refund_no, r.order_id, r.status, r.reason_type, r.reason, r.reject_reason,
                   r.amount, r.create_time, r.expire_time, r.refund_time,
                   r.arbitrate_remark, r.arbitrate_time,
                   o.order_no, o.product_title
            FROM ct_refund r
            JOIN ct_order o ON o.id = r.order_id
            WHERE r.refund_no = #{refundNo}
            """)
    Map<String, Object> selectRefundDetail(@Param("refundNo") String refundNo);

    /** 仲裁 CAS：待仲裁(1) → 退款中(2)/已驳回(4)，同时写仲裁三件套 */
    @Update("""
            UPDATE ct_refund
            SET status = #{to},
                arbitrate_remark = #{remark},
                arbitrate_time = NOW()
            WHERE refund_no = #{refundNo} AND status = #{from}
            """)
    int casRefundStatus(@Param("refundNo") String refundNo, @Param("from") int from,
                        @Param("to") int to, @Param("remark") String remark);

    // ---------------------------------------------------------------- 结算 AD26~AD27

    @Select("""
            <script>
            SELECT st.id, st.out_bill_no, st.order_id, st.seller_id, st.total_amount, st.platform_fee,
                   st.amount, st.status, st.retry_count, st.fail_reason, st.create_time, st.next_retry_time,
                   o.order_no, o.product_title,
                   u.nickname AS seller_nickname
            FROM ct_settlement st
            JOIN ct_order o ON o.id = st.order_id
            JOIN ct_user u ON u.id = st.seller_id
            <where>
              <if test="schoolId != null"> AND o.school_id = #{schoolId} </if>
              <if test="status != null"> AND st.status = #{status} </if>
            </where>
            ORDER BY st.status = 5 DESC, st.status = 4 DESC, st.create_time DESC
            LIMIT #{fetch} OFFSET #{offset}
            </script>
            """)
    List<Map<String, Object>> selectSettlements(@Param("schoolId") Integer schoolId,
                                                @Param("status") Integer status,
                                                @Param("fetch") int fetch,
                                                @Param("offset") int offset);

    /** school_id 经 ct_order join 过滤（与 selectSettlements 同口径）；ct_user 仅取列名不参与过滤故不 join */
    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_settlement st
            JOIN ct_order o ON o.id = st.order_id
            <where>
              <if test="schoolId != null"> AND o.school_id = #{schoolId} </if>
              <if test="status != null"> AND st.status = #{status} </if>
            </where>
            </script>
            """)
    int countSettlements(@Param("schoolId") Integer schoolId, @Param("status") Integer status);

    @Select("SELECT id, out_bill_no, order_id, status FROM ct_settlement WHERE out_bill_no = #{billNo} LIMIT 1")
    Map<String, Object> selectSettlement(@Param("billNo") String billNo);

    /** 手动重试 CAS：失败重试(4)/转人工(5) → 待转账(0) */
    @Update("""
            UPDATE ct_settlement
            SET status = #{to}, fail_reason = ''
            WHERE out_bill_no = #{billNo} AND status = #{from}
            """)
    int casSettlementStatus(@Param("billNo") String billNo, @Param("from") int from, @Param("to") int to);

    // ---------------------------------------------------------------- 求购 AD29~AD31

    @Select("""
            <script>
            SELECT w.id, w.school_id, w.user_id, w.title, w.budget_min, w.budget_max, w.status,
                   w.view_count, w.contact_count, w.create_time, w.expire_time,
                   u.nickname AS publisher_nickname, c.name AS category_name,
                   s.name AS school_name
            FROM ct_wanted w
            JOIN ct_user u ON u.id = w.user_id
            LEFT JOIN ct_category c ON c.id = w.category_id
            LEFT JOIN ct_school s ON s.id = w.school_id
            <where>
              <if test="schoolId != null"> AND w.school_id = #{schoolId} </if>
              <if test="status != null"> AND w.status = #{status} </if>
              <if test="kw != null and kw != ''"> AND w.title LIKE CONCAT('%', #{kw}, '%') </if>
            </where>
            ORDER BY w.create_time DESC, w.id DESC
            LIMIT #{fetch} OFFSET #{offset}
            </script>
            """)
    List<Map<String, Object>> selectWanted(@Param("schoolId") Integer schoolId,
                                           @Param("status") Integer status,
                                           @Param("kw") String kw,
                                           @Param("fetch") int fetch,
                                           @Param("offset") int offset);

    /** 过滤条件全部落在 ct_wanted 上，与 countProducts 一致无需 join */
    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_wanted w
            <where>
              <if test="schoolId != null"> AND w.school_id = #{schoolId} </if>
              <if test="status != null"> AND w.status = #{status} </if>
              <if test="kw != null and kw != ''"> AND w.title LIKE CONCAT('%', #{kw}, '%') </if>
            </where>
            </script>
            """)
    int countWanted(@Param("schoolId") Integer schoolId, @Param("status") Integer status, @Param("kw") String kw);

    /** school_id 供 Service 层点操作的数据范围校验（requireWantedInScope）反查使用 */
    @Select("""
            SELECT w.id, w.school_id, w.title, w.description, w.budget_min, w.budget_max, w.status, w.view_count,
                   w.contact_count, w.create_time, w.expire_time,
                   u.nickname AS publisher_nickname, c.name AS category_name
            FROM ct_wanted w
            JOIN ct_user u ON u.id = w.user_id
            LEFT JOIN ct_category c ON c.id = w.category_id
            WHERE w.id = #{id}
            """)
    Map<String, Object> selectWantedDetail(@Param("id") Long id);

    /** 求购强制下架：0有效 → 4违规下架 */
    @Update("UPDATE ct_wanted SET status = 4, close_reason = #{reason} WHERE id = #{id} AND status = 0")
    int casOffShelfWanted(@Param("id") Long id, @Param("reason") String reason);

    // ---------------------------------------------------------------- 看板 AD34/AD35
    // 数据范围：schoolId 非 null（校级）时过滤，null（全平台）不过滤——与列表口径一致

    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_order
            WHERE trade_status IN (1,2,3) AND create_time >= #{since}
              <if test="schoolId != null"> AND school_id = #{schoolId} </if>
            </script>
            """)
    int countOrdersSince(@Param("schoolId") Integer schoolId, @Param("since") LocalDateTime since);

    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_user
            WHERE create_time >= #{since}
              <if test="schoolId != null"> AND school_id = #{schoolId} </if>
            </script>
            """)
    int countNewUsersSince(@Param("schoolId") Integer schoolId, @Param("since") LocalDateTime since);

    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_product WHERE status = 0
              <if test="schoolId != null"> AND school_id = #{schoolId} </if>
            </script>
            """)
    int countOnSaleProducts(@Param("schoolId") Integer schoolId);

    @Select("""
            <script>
            SELECT COALESCE(SUM(total_amount), 0) FROM ct_order
            WHERE trade_status IN (1,2,3) AND create_time >= #{since}
              <if test="schoolId != null"> AND school_id = #{schoolId} </if>
            </script>
            """)
    BigDecimal sumGmvSince(@Param("schoolId") Integer schoolId, @Param("since") LocalDateTime since);

    @Select("""
            <script>
            SELECT COALESCE(SUM(platform_fee), 0) FROM ct_order
            WHERE trade_status IN (1,2,3) AND create_time >= #{since}
              <if test="schoolId != null"> AND school_id = #{schoolId} </if>
            </script>
            """)
    BigDecimal sumFeeSince(@Param("schoolId") Integer schoolId, @Param("since") LocalDateTime since);

    /**
     * 退款/结算待办计数。
     *
     * <p>「本校」口径：refund/settlement 表没有 school_id，经订单 join 过滤
     * （与退款列表 {@code selectRefunds} 的 join 方式一致）。
     */
    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_refund r
            JOIN ct_order o ON o.id = r.order_id
            WHERE r.status IN (0, 1)
              <if test="schoolId != null"> AND o.school_id = #{schoolId} </if>
            </script>
            """)
    int countPendingRefunds(@Param("schoolId") Integer schoolId);

    @Select("""
            <script>
            SELECT COUNT(*) FROM ct_settlement st
            JOIN ct_order o ON o.id = st.order_id
            WHERE st.status IN (4, 5)
              <if test="schoolId != null"> AND o.school_id = #{schoolId} </if>
            </script>
            """)
    int countFailedSettlements(@Param("schoolId") Integer schoolId);

    /** 折线数据：按天分组 */
    @Select("""
            <script>
            SELECT DATE(create_time) AS d, COUNT(*) AS cnt, COALESCE(SUM(total_amount),0) AS gmv
            FROM ct_order
            WHERE trade_status IN (1,2,3) AND create_time >= #{since}
              <if test="schoolId != null"> AND school_id = #{schoolId} </if>
            GROUP BY DATE(create_time)
            ORDER BY d
            </script>
            """)
    List<Map<String, Object>> orderTrendSince(@Param("schoolId") Integer schoolId, @Param("since") LocalDateTime since);

    @Select("""
            <script>
            SELECT DATE(create_time) AS d, COUNT(*) AS cnt
            FROM ct_user
            WHERE create_time >= #{since}
              <if test="schoolId != null"> AND school_id = #{schoolId} </if>
            GROUP BY DATE(create_time)
            ORDER BY d
            </script>
            """)
    List<Map<String, Object>> userTrendSince(@Param("schoolId") Integer schoolId, @Param("since") LocalDateTime since);

    // ---------------------------------------------------------------- 对账 AD28

    /**
     * 对账口径：refunded = 已退款订单（trade_status=6）的 <b>买家实付全额</b>
     * （{@code total_amount}，退款是全额退 {@code amount = total_amount}）；
     * 不能用 {@code settle_amount}（那是卖家应结，比实付少了平台服务费，
     * 会把退款额少算一个费率）。gmv/fee 只算有效交易（1,2,3）。
     */
    @Select("""
            <script>
            SELECT
              COALESCE(SUM(CASE WHEN trade_status IN (1,2,3) THEN total_amount ELSE 0 END), 0) AS gmv,
              COALESCE(SUM(CASE WHEN trade_status IN (1,2,3) THEN platform_fee ELSE 0 END), 0) AS fee,
              COALESCE(SUM(CASE WHEN trade_status = 6 THEN total_amount ELSE 0 END), 0) AS refunded
            FROM ct_order
            WHERE create_time >= #{begin} AND create_time &lt; #{end}
              <if test="schoolId != null"> AND school_id = #{schoolId} </if>
            </script>
            """)
    Map<String, Object> financeDaily(@Param("schoolId") Integer schoolId,
                                     @Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);
}
