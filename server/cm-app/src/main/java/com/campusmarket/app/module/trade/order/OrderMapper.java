package com.campusmarket.app.module.trade.order;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 订单读写。
 *
 * <p><b>所有状态流转都是 CAS</b>（{@code UPDATE ... WHERE trade_status = 旧值}），
 * 没有一处 SELECT 后判断再 UPDATE。原因：
 * <ol>
 *   <li>支付回调会重推、可能乱序，前端还会主动补偿查单，同一个状态变更会有 2~3 个并发来源；</li>
 *   <li>「先查后改」在 REPEATABLE READ 下读到的是快照，两个请求都看到「待支付」然后都改成「待交付」，
 *       表现出来就是消息被推两次、结算单建两笔（虽然唯一索引会兜住，但那是最后一道闸，不是第一道）。</li>
 * </ol>
 * CAS 失败（影响 0 行）在业务上就等价于「别人已经处理过了」，调用方据此返回幂等结果。
 */
@Mapper
public interface OrderMapper {

    String COLUMNS = """
            id, order_no, school_id, product_id, buyer_id, seller_id,
            product_title, product_cover, total_amount, platform_fee, settle_amount, fee_rate,
            trade_status, pay_status, contact_name, contact_phone_cipher, contact_phone_tail,
            delivery_type, meet_place, remark,
            pay_expire_time, pay_time, deliver_time, auto_confirm_time, finish_time,
            cancel_time, cancel_reason, confirm_type, create_time, update_time
            """;

    /**
     * 插入订单。
     *
     * <p><b>故意不先 SELECT 查重</b>（§1.7）：{@code uk_product_active} 是
     * {@code (product_id, active_flag)} 唯一索引，并发下的最终防线就在数据库。
     * 先查后插有窗口期，捕 1062 没有。调用方负责把 1062 翻译成「幂等返回已有单」或 `3004`。
     */
    @Insert("""
            INSERT INTO ct_order
              (order_no, school_id, product_id, buyer_id, seller_id,
               product_title, product_cover, total_amount, platform_fee, settle_amount, fee_rate,
               trade_status, pay_status, contact_name, contact_phone_cipher, contact_phone_tail,
               delivery_type, meet_place, remark, pay_expire_time, confirm_type)
            VALUES
              (#{orderNo}, #{schoolId}, #{productId}, #{buyerId}, #{sellerId},
               #{productTitle}, #{productCover}, #{totalAmount}, #{platformFee}, #{settleAmount}, #{feeRate},
               #{tradeStatus}, #{payStatus}, #{contactName}, #{contactPhoneCipher}, #{contactPhoneTail},
               #{deliveryType}, #{meetPlace}, #{remark}, #{payExpireTime}, #{confirmType})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Order order);

    @Select("SELECT " + COLUMNS + " FROM ct_order WHERE order_no = #{orderNo}")
    Order selectByNo(@Param("orderNo") String orderNo);

    @Select("SELECT " + COLUMNS + " FROM ct_order WHERE id = #{id}")
    Order selectById(@Param("id") Long id);

    /**
     * 同买家 + 同商品的未支付有效单。用于 1062 时判断「是我自己重复点了」还是「被别人抢先」。
     *
     * <p>只认 {@code trade_status=0}：若买家有一笔已支付的同商品订单（不可能，商品已占），
     * 或已取消的单（{@code active_flag} 为 NULL 不占位），都不该被当成幂等命中。
     */
    @Select("SELECT " + COLUMNS + " FROM ct_order"
            + " WHERE product_id = #{productId}"
            + "   AND buyer_id = #{buyerId}"
            + "   AND trade_status = 0"
            + "   AND active_flag = 1"
            + " ORDER BY id DESC LIMIT 1")
    Order selectReusableUnpaid(@Param("productId") Long productId, @Param("buyerId") Long buyerId);

    /** 支付成功：0→1，同时把 {@code pay_status} 置 1。两个条件都带上，重复回调影响 0 行 */
    @Update("""
            UPDATE ct_order
            SET trade_status = 1, pay_status = 1, pay_time = #{payTime}
            WHERE id = #{id} AND trade_status = 0 AND pay_status = 0
            """)
    int casPaySuccess(@Param("id") Long id, @Param("payTime") LocalDateTime payTime);

    /**
     * 取消/超时关闭：0→4，并把 {@code cancel_time}/{@code cancel_reason} 落库。
     *
     * <p>{@code AND trade_status = 0} 是关键：已支付的订单不允许被这条路径取消，
     * 必须走退款。少了这个条件，超时扫描会把刚付完款的订单关掉，钱收了货却没了。
     */
    @Update("""
            UPDATE ct_order
            SET trade_status = 4, cancel_time = #{now}, cancel_reason = #{reason}
            WHERE id = #{id} AND trade_status = 0
            """)
    int casCancel(@Param("id") Long id,
                  @Param("reason") String reason,
                  @Param("now") LocalDateTime now);

    /**
     * 兜底：钱到了，但订单已经取消（{@code trade_status=4}）。
     *
     * <p>这不是假想场景：买家在支付页停留、30 分钟到点我们关单，他正好在关单那一秒点了确认支付。
     * 微信侧可能已经扣款成功，于是回调落在一个人已经放弃的订单上。
     *
     * <p>处理原则是<b>钱不能丢</b>：直接把订单推进到「退款中」（{@code trade_status=5}）并标记已支付，
     * 由退款流程原路退回；而不是把钱当成「订单不存在」忽略掉。
     * 若这里影响 0 行，说明订单既不是待支付也不是已取消（例如已完成），
     * 属于真正的异常，调用方必须打 ERROR 告警交给人工。
     */
    @Update("""
            UPDATE ct_order
            SET trade_status = 5, pay_status = 1, pay_time = #{payTime}
            WHERE id = #{id} AND trade_status = 4 AND pay_status = 0
            """)
    int casPaidAfterCancel(@Param("id") Long id, @Param("payTime") LocalDateTime payTime);

    /** 卖家提交凭证：1→2（档 5 用，先定义好，避免那时再改一次表映射） */    @Update("""
            UPDATE ct_order
            SET trade_status = 2, deliver_time = #{deliverTime}, auto_confirm_time = #{autoConfirmTime}
            WHERE id = #{id} AND trade_status = 1
            """)
    int casDeliver(@Param("id") Long id,
                   @Param("deliverTime") LocalDateTime deliverTime,
                   @Param("autoConfirmTime") LocalDateTime autoConfirmTime);

    /** 买家确认收货：2→3。MARKET 唯一的完成入口（卖家调一律 1003） */
    @Update("""
            UPDATE ct_order
            SET trade_status = 3, finish_time = #{finishTime}, confirm_type = #{confirmType}
            WHERE id = #{id} AND trade_status = 2
            """)
    int casFinish(@Param("id") Long id,
                  @Param("finishTime") LocalDateTime finishTime,
                  @Param("confirmType") int confirmType);

    /**
     * 我的订单列表（O05）。买卖两视角共用一条 SQL，靠 {@code buy} 切换 join 与 where。
     *
     * <p>游标用 {@code (create_time, id)} 复合：单字段时间在「同一秒下了两单」时会漏行或重复，
     * 而订单列表恰恰容易出现同秒多单（连点、脚本）。
     */
    @Select("""
            <script>
            SELECT o.order_no, o.product_id, o.product_title, o.product_cover, o.total_amount,
                   o.trade_status, o.create_time, o.pay_expire_time, o.auto_confirm_time,
                   o.buyer_id, o.seller_id, o.id AS cursor_id,
                   cp.nickname AS counterparty_nickname, cp.avatar AS counterparty_avatar
            FROM ct_order o
            JOIN ct_user cp ON cp.id =
            <choose>
              <when test="buy">o.seller_id</when>
              <otherwise>o.buyer_id</otherwise>
            </choose>
            WHERE
            <choose>
              <when test="buy">o.buyer_id = #{uid}</when>
              <otherwise>o.seller_id = #{uid}</otherwise>
            </choose>
            <if test="statuses != null and statuses.size() > 0">
              AND o.trade_status IN
              <foreach collection="statuses" item="st" open="(" separator="," close=")">#{st}</foreach>
            </if>
            <if test="cursorTime != null">
              AND (o.create_time &lt; #{cursorTime} OR (o.create_time = #{cursorTime} AND o.id &lt; #{cursorId}))
            </if>
            ORDER BY o.create_time DESC, o.id DESC
            LIMIT #{fetch}
            </script>
            """)
    List<OrderListRow> selectPage(@Param("uid") Long uid,
                                  @Param("buy") boolean buy,
                                  @Param("statuses") Collection<Integer> statuses,
                                  @Param("cursorTime") LocalDateTime cursorTime,
                                  @Param("cursorId") Long cursorId,
                                  @Param("fetch") int fetch);

    /**
     * 订单详情（O06）。一次 join 取订单 + 买卖双方昵称/头像 + 商品成色。
     *
     * <p>成色必须从 {@code ct_product} 现取而不是订单快照：成色不影响钱，
     * 且商品被编辑成色后买家看到的应是当前描述（标题/封面则必须快照，因为那是「买了什么」）。
     */
    @Select("""
            SELECT o.id, o.order_no, o.school_id, o.product_id, o.buyer_id, o.seller_id,
                   o.product_title, o.product_cover, o.total_amount, o.platform_fee, o.settle_amount,
                   o.trade_status, o.pay_status, o.contact_name, o.contact_phone_cipher, o.contact_phone_tail,
                   o.delivery_type, o.meet_place, o.remark,
                   o.pay_expire_time, o.pay_time, o.deliver_time, o.auto_confirm_time,
                   o.finish_time, o.cancel_time, o.cancel_reason, o.confirm_type, o.create_time,
                   p.cond_level, p.contact_phone_cipher AS product_contact_cipher,
                   p.contact_phone_tail AS product_contact_tail,
                   b.nickname AS buyer_nickname, b.avatar AS buyer_avatar,
                   s.nickname AS seller_nickname, s.avatar AS seller_avatar
            FROM ct_order o
            LEFT JOIN ct_product p ON p.id = o.product_id
            JOIN ct_user b ON b.id = o.buyer_id
            JOIN ct_user s ON s.id = o.seller_id
            WHERE o.order_no = #{orderNo}
            """)
    OrderDetailRow selectDetail(@Param("orderNo") String orderNo);

    /**
     * 超时未支付订单（供定时任务与惰性关闭使用）。
     *
     * <p>条件只有 {@code trade_status} + {@code pay_expire_time}，<b>不叠加商品状态</b>
     * ——这是原项目踩过的坑：叠加后一旦商品状态先行变化，订单永远扫不到，卡单 29 天。
     *
     * <p>注意这里没有 {@code <script>} 包裹，所以比较符用裸 {@code <}：
     * 注解 SQL 不做 XML 解析，写 {@code &lt;} 会被原样发给 MySQL 变成语法错误。
     */
    @Select("SELECT " + COLUMNS + " FROM ct_order"
            + " WHERE trade_status = 0 AND pay_expire_time < #{now}"
            + " ORDER BY pay_expire_time LIMIT #{limit}")
    List<Order> selectExpiredUnpaid(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 买家最近一笔订单的联系人，用于 O01 的 {@code defaultContact} 回填 */
    @Select("""
            SELECT contact_name, contact_phone_cipher
            FROM ct_order
            WHERE buyer_id = #{buyerId} AND contact_phone_cipher IS NOT NULL
            ORDER BY id DESC
            LIMIT 1
            """)
    Order selectLastContact(@Param("buyerId") Long buyerId);

    // ---------------------------------------------------------------- 档 5：凭证 / 自动确认

    /**
     * 写入交付凭证（1-3 张）。
     *
     * <p><b>只在 1→2 的 CAS 成功之后调用</b>，所以不需要「按 URL 去重」：
     * 状态机保证这条路径只走一次。重复提交走到的是「已是待确认 → 直接返回当前状态」的分支，
     * 不会重复插图。库里也没有 {@code (order_id,url)} 唯一键——
     * 加唯一键反而会把「同一张图确实被传两次」变成 1062 异常，收益为零。
     */
    @Insert("""
            <script>
            INSERT INTO ct_order_proof (order_id, url, sort) VALUES
            <foreach collection="urls" item="url" index="idx" separator=",">
              (#{orderId}, #{url}, #{idx})
            </foreach>
            </script>
            """)
    int insertProofs(@Param("orderId") Long orderId, @Param("urls") List<String> urls);

    @Select("SELECT url FROM ct_order_proof WHERE order_id = #{orderId} ORDER BY sort, id")
    List<String> selectProofUrls(@Param("orderId") Long orderId);

    /**
     * 到点应自动确认收货的订单（{@code trade_status=2} 且 {@code auto_confirm_time} 已过）。
     *
     * <p>与超时关单一样，条件只看订单自身状态 + 时间，<b>不叠加商品状态</b>——
     * 叠加后一旦商品先被改（违规下架、卖家删除），订单永远扫不到，钱就卡在平台里。
     */
    @Select("SELECT " + COLUMNS + " FROM ct_order"
            + " WHERE trade_status = 2 AND auto_confirm_time IS NOT NULL AND auto_confirm_time <= #{now}"
            + " ORDER BY auto_confirm_time LIMIT #{limit}")
    List<Order> selectDueToConfirm(@Param("now") LocalDateTime now, @Param("limit") int limit);

    // ---------------------------------------------------------------- 档 6：退款

    /**
     * 申请退款：待交付(1) / 待确认(2) → 退款中(5)。
     *
     * <p>只有这两个状态可退（契约 R01「trade_status in (1,2)」）。CAS 保证并发下
     * 「申请退款」与「确认收货」「上传凭证」三路推进只成功一路。
     */
    @Update("""
            UPDATE ct_order
            SET trade_status = 5
            WHERE id = #{id} AND trade_status IN (1, 2)
            """)
    int casRefunding(@Param("id") Long id);

    /**
     * 退款到账：退款中(5) → 已退款(6)，{@code pay_status} 置 2（已退款）。
     *
     * <p>{@code pay_status=2} 是资金维度的终态：钱已经原路退回买家。
     */
    @Update("""
            UPDATE ct_order
            SET trade_status = 6, pay_status = 2
            WHERE id = #{id} AND trade_status = 5
            """)
    int casRefunded(@Param("id") Long id);

    /**
     * 买家撤回退款：退款中(5) → 待交付(1) 或 待确认(2)。
     *
     * <p>回到哪个状态由 {@code deliver_time} 判断：卖家还没交付过 → 待交付(1)，
     * 已交付 → 待确认(2)。这符合契约 R05「按 deliver_time 判断」。
     * {@code pay_status} 恢复为 1（钱还在平台，未退）。
     */
    @Update("""
            UPDATE ct_order
            SET trade_status = CASE WHEN deliver_time IS NULL THEN 1 ELSE 2 END,
                pay_status = 1
            WHERE id = #{id} AND trade_status = 5
            """)
    int casWithdrawRefund(@Param("id") Long id);

    /** 我的主页四格之一：买入单数（任意状态，P16 overview 用）。 */
    @Select("SELECT COUNT(*) FROM ct_order WHERE buyer_id = #{uid}")
    long countBought(@Param("uid") Long uid);
}
