package com.campusmarket.app.module.market.product;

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
 * 商品（{@code ct_product}）。
 *
 * <p><b>所有查询都强制带 {@code school_id}</b>：学校是数据边界（BR-07），
 * 跨校浏览只能通过切校换 token 实现，不存在「先查全库再过滤」的用法。
 *
 * <p><b>游标比较为什么把参数写在左边</b>：MyBatis 的注解 SQL 会先当 XML 解析，
 * {@code <} 必须转义成 {@code &lt;}，而 {@code >} 不用。写成
 * {@code #{t} > p.rank_time} 与 {@code p.rank_time < #{t}} 语义完全等价（MySQL 优化器
 * 会把常量换到右边照样用索引），但可读性与可维护性差一截——这里的注释就是为此而写，
 * 别「顺手调换顺序」，调换后必须补 {@code &lt;}，否则启动即 SQL 解析失败。
 */
@Mapper
public interface ProductMapper {

    String COLUMNS = """
            id, school_id, seller_id, category_id, title, description, price, orig_price, cond_level,
            cover_url, image_count, delivery_type, meet_place, contact_phone_cipher, contact_phone_tail,
            contact_wechat, contact_qq, status, status_reason, view_count, favorite_count,
            rank_time, onsale_time, sold_time, create_time, update_time
            """;

    // ------------------------------------------------------------------ 写

    @Insert("""
            INSERT INTO ct_product (school_id, seller_id, category_id, title, description, price, orig_price,
                                    cond_level, cover_url, image_count, delivery_type, meet_place,
                                    contact_phone_cipher, contact_phone_tail, contact_wechat, contact_qq,
                                    status, rank_time, onsale_time)
            VALUES (#{schoolId}, #{sellerId}, #{categoryId}, #{title}, #{description}, #{price}, #{origPrice},
                    #{condLevel}, #{coverUrl}, #{imageCount}, #{deliveryType}, #{meetPlace},
                    #{contactPhoneCipher,jdbcType=VARBINARY}, #{contactPhoneTail}, #{contactWechat}, #{contactQq},
                    #{status}, #{rankTime}, #{onsaleTime})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Product product);

    /**
     * 编辑（API-P10）：只更新内容字段与联系方式，<b>不动 {@code rank_time}</b>。
     *
     * <p>改价不刷新排名是刻意的——否则卖家可以反复微调价格把自己刷回首页顶部。
     */
    @Update("""
            UPDATE ct_product
            SET title = #{title}, description = #{description}, category_id = #{categoryId},
                cond_level = #{condLevel}, price = #{price}, orig_price = #{origPrice},
                delivery_type = #{deliveryType}, meet_place = #{meetPlace},
                contact_phone_cipher = #{contactPhoneCipher,jdbcType=VARBINARY},
                contact_phone_tail = #{contactPhoneTail},
                contact_wechat = #{contactWechat}, contact_qq = #{contactQq},
                cover_url = #{coverUrl}, image_count = #{imageCount}
            WHERE id = #{id} AND seller_id = #{sellerId}
            """)
    int updateContent(Product product);

    /**
     * 上架（API-P11）：{@code OFF_SHELF → ON_SALE}，用 CAS 而不是「先查状态再更新」。
     *
     * <p>CAS 的好处是并发下只有一方成功，不需要事务 + 行锁；影响 0 行就说明状态已变，
     * 统一回 {@code 3002} 让前端刷新，不去区分「不是你的商品」还是「状态不对」——
     * 区分了等于告诉调用方「这个 id 存在」。
     *
     * <p>同时刷新 {@code rank_time = NOW()}：重新上架的商品应该回到首页新上，
     * 否则用户下架再上架永远看不到自己的商品。
     */
    @Update("""
            UPDATE ct_product
            SET status = 0, onsale_time = NOW(), rank_time = NOW()
            WHERE id = #{id} AND seller_id = #{sellerId} AND status = 1
            """)
    int casOnShelf(@Param("id") Long id, @Param("sellerId") Long sellerId);

    @Update("""
            UPDATE ct_product
            SET status = 1
            WHERE id = #{id} AND seller_id = #{sellerId} AND status = 0
            """)
    int casOffShelf(@Param("id") Long id, @Param("sellerId") Long sellerId);

    /**
     * 注销账号时批量下架卖家全部在售商品（{@code status=0 → 1}）。
     *
     * <p>注销不删商品行（历史订单/退款要回查快照），但继续留在广场会让买家下单给
     * 一个已注销账号，所以必须一次性下架。已售出/交易中的商品由接口前置校验拦截，
     * 这里只处理真正在售的。
     */
    @Update("""
            UPDATE ct_product
            SET status = 1
            WHERE seller_id = #{sellerId} AND status = 0
            """)
    int offShelfOnSaleBySeller(@Param("sellerId") Long sellerId);

    /**
     * 逻辑删除（API-P12）：{@code status=5}。
     *
     * <p>不物理删除的原因：订单、退款、结算都要回查商品快照；删了行会让历史订单的
     * join 变成 null，凭证与客服排查全部断链。
     */
    @Update("""
            UPDATE ct_product
            SET status = 5
            WHERE id = #{id} AND seller_id = #{sellerId} AND status IN (0, 1)
            """)
    int softDelete(@Param("id") Long id, @Param("sellerId") Long sellerId);

    /**
     * 浏览数 +1（旁路异步，不在请求线程里做）。
     *
     * <p>用 {@code view_count = view_count + 1} 而不是先读再写：读改写会在并发下丢计数，
     * 而这种 +1 场景正确性的标准就是「别丢」。
     */
    @Update("UPDATE ct_product SET view_count = view_count + 1 WHERE id = #{id}")
    int incrementView(@Param("id") Long id);

    /**
     * 分享加权（API-P08）：把 {@code rank_time} 往后推。
     *
     * <p>公式 {@code rank_time = LEAST(create_time + capHours, GREATEST(rank_time, NOW()) + boostHours)}：
     * <ul>
     *   <li>{@code GREATEST(rank_time, NOW())} —— 已因分享被推到未来的商品，不能把时间往回拨
     *       （否则第二次分享反而降权）</li>
     *   <li>{@code LEAST(create_time + capHours)} —— 累计加权有上限，
     *       防止商品靠反复分享长期霸榜（PRD D 方案「累计上限 48h」）</li>
     * </ul>
     */
    @Update("""
            UPDATE ct_product
            SET rank_time = LEAST(DATE_ADD(create_time, INTERVAL #{capHours} HOUR),
                                  DATE_ADD(GREATEST(rank_time, NOW()), INTERVAL #{boostHours} HOUR))
            WHERE id = #{id}
            """)
    int applyShareBoost(@Param("id") Long id,
                        @Param("boostHours") int boostHours,
                        @Param("capHours") int capHours);

    /** 收藏数 +1 / -1 都在这里，避免两处各写一条 UPDATE 后不一致 */
    @Update("UPDATE ct_product SET favorite_count = GREATEST(0, favorite_count + #{delta}) WHERE id = #{id}")
    int adjustFavoriteCount(@Param("id") Long id, @Param("delta") int delta);

    /**
     * 下单占货：在售(0) → 交易中(2)。
     *
     * <p><b>这是下单事务里的第二道闸</b>（第一道是 {@code ct_order} 的
     * {@code uk_product_active} 唯一索引）。两道都要：
     * <ul>
     *   <li>唯一索引防的是「一个商品两个有效订单」，跨连接也有效；</li>
     *   <li>这条 CAS 防的是「订单建好了但商品还显示在售」的中间态——
     *       没有它，别人在商品列表里仍能点进来下单，虽然最终会撞索引，
     *       但用户看到的是「这个商品明明还在卖，点进去说被别人抢先了」。</li>
     * </ul>
     * 影响 0 行意味着商品状态已不是「在售」（刚被别人买走 / 卖家下架 / 已删除），
     * 调用方必须回滚整个下单事务并报 {@code 3004}。
     */
    @Update("UPDATE ct_product SET status = 2 WHERE id = #{id} AND status = 0")
    int casLockForSale(@Param("id") Long id);

    /**
     * 取消/超时关闭时把商品放回在售：交易中(2) → 在售(0)。
     *
     * <p>带 {@code status = 2} 条件而不是无条件置 0：如果这期间卖家自己下架了
     * （不可能，交易中禁止下架，但状态可能被后台改成违规下架），
     * 无条件置 0 会把一个违规商品重新上架。
     */
    @Update("UPDATE ct_product SET status = 0 WHERE id = #{id} AND status = 2")
    int casReleaseToOnSale(@Param("id") Long id);

    /**
     * 成交：交易中(2) → 已售出(3)，并落 {@code sold_time}。
     *
     * <p>在「确认收货」事务里调用，与订单置 FINISHED 同一个事务：订单完成了但商品还在
     * 「交易中」，商品列表会一直显示一个买不到的东西。
     *
     * <p>影响 0 行不算失败：可能是退款流程先把商品放回了在售，或后台把商品下架了。
     * 这时候订单照样应该完成（钱已经付了、货已经交了），所以调用方只记日志不回滚。
     */
    @Update("UPDATE ct_product SET status = 3, sold_time = #{soldTime} WHERE id = #{id} AND status = 2")
    int casSold(@Param("id") Long id, @Param("soldTime") LocalDateTime soldTime);

    // ------------------------------------------------------------------ 读

    @Select("SELECT " + COLUMNS + " FROM ct_product WHERE id = #{id}")
    Product selectById(@Param("id") Long id);

    /**
     * 只取校验/下单需要的字段，避免把 1200 字的 description 也读出来。
     *
     * <p><b>{@code price} 必须在这里</b>：上架（P11）要在 CAS 之前重新校验价格下限，
     * 少读一列会让 {@code price} 为 null、被当成「没填售价」拒掉——这个坑由冒烟测试发现
     * （编译与单测都不会报错，只有真的点一次「上架」才会暴露）。
     *
     * <p>{@code title} / {@code cover_url} 放在这里，是因为下单要把它们**快照**进
     * {@code ct_order.product_title/product_cover}：商品之后被编辑或删除，订单详情仍要能显示
     * 「当时买的是什么」。为此再发一次查询不值得，一列 60 字节的字符串也不值得省。
     *
     * <p>{@code delivery_type} / {@code meet_place} 同样是为了确认订单页：
     * 少了这两列，确认页的交付方式会恒为「面交」、约见地点恒为空——
     * 编译通过、单测通过，只有真的点一次「确认订单」才看得出来。
     */
    @Select("SELECT id, school_id, seller_id, category_id, title, cover_url, cond_level, price, status,"
            + " delivery_type, meet_place FROM ct_product WHERE id = #{id}")
    Product selectHeader(@Param("id") Long id);

    /**
     * 分享加权后的实际排序时间。
     *
     * <p>加权公式里有 {@code LEAST(create_time + cap)} 的截断，所以「截止时间」不能简单用
     * {@code now + boostHours} 算——商品已经接近累计上限时，真实加权会提前结束。
     * 回读一次比让前端显示一个偏晚的时间更诚实。
     */
    @Select("SELECT rank_time FROM ct_product WHERE id = #{id}")
    LocalDateTime selectRankTime(@Param("id") Long id);

    /**
     * 详情（API-P04）。一次 join 商品 + 学校 + 分类 + 卖家。
     *
     * <p>{@code LEFT JOIN ct_school} 给卖家学校用：卖家可能还没选校（{@code school_id} 为 null），
     * 用 INNER JOIN 会让整个商品查不出来——这是「买家看不到商品但卖家自己能看到」的典型原因。
     */
    @Select("""
            SELECT p.id, p.school_id, p.seller_id, p.category_id, p.title, p.description,
                   p.price, p.orig_price, p.cond_level, p.delivery_type, p.meet_place,
                   p.status, p.view_count, p.favorite_count, p.rank_time, p.create_time,
                   c.name AS category_name,
                   s.name AS school_name, s.short_name AS school_short_name,
                   u.nickname AS seller_nickname, u.avatar AS seller_avatar,
                   u.create_time AS seller_joined_at,
                   su.name AS seller_school_name,
                   (SELECT COUNT(*) FROM ct_order o WHERE o.seller_id = p.seller_id AND o.trade_status = 3) AS sold_count
            FROM ct_product p
            JOIN ct_school s ON s.id = p.school_id
            JOIN ct_category c ON c.id = p.category_id
            JOIN ct_user u ON u.id = p.seller_id
            LEFT JOIN ct_school su ON su.id = u.school_id
            WHERE p.id = #{id}
            """)
    ProductDetailRow selectDetail(@Param("id") Long id);

    /**
     * 列表（API-P02 / P03 共用查询体）。
     *
     * <p><b>调用方必须传入 schoolId 且非空</b>（未选校在 Service 层已拦成 1007）。
     *
     * <p>排序三选一，游标条件随排序键变化，见类注释里关于 {@code >} 与 {@code <} 的说明。
     * 取 {@code limit + 1} 条来判断 {@code hasMore}，比额外跑一次 COUNT 便宜得多。
     *
     * @param kwPattern 已转义并加 {@code %} 的搜索词；为 null 表示不搜索
     */
    @Select("""
            <script>
            SELECT p.id, p.title, p.price, p.orig_price, p.cover_url, p.cond_level,
                   p.school_id, p.rank_time, p.status, p.view_count, p.favorite_count
            FROM ct_product p
            <if test="kwPattern != null">
              JOIN ct_category c ON c.id = p.category_id
            </if>
            WHERE p.school_id = #{schoolId}
              AND p.status = 0
              <if test="categoryId != null">AND p.category_id = #{categoryId}</if>
              <if test="priceMin != null">AND p.price &gt;= #{priceMin}</if>
              <if test="priceMax != null">AND p.price &lt;= #{priceMax}</if>
              <if test="condLevels != null and condLevels.size() > 0">
                AND p.cond_level IN
                <foreach collection="condLevels" item="lv" open="(" separator="," close=")">#{lv}</foreach>
              </if>
              <if test="kwPattern != null">
                AND (p.title LIKE #{kwPattern} OR c.name LIKE #{kwPattern})
              </if>
              <if test="cursorId != null">
                <choose>
                  <when test="sortAsc">
                    AND (p.price &gt; #{cursorPrice} OR (p.price = #{cursorPrice} AND #{cursorId} &gt; p.id))
                  </when>
                  <when test="sortDesc">
                    AND (#{cursorPrice} &gt; p.price OR (#{cursorPrice} = p.price AND #{cursorId} &gt; p.id))
                  </when>
                  <otherwise>
                    AND (#{cursorTime} &gt; p.rank_time OR (#{cursorTime} = p.rank_time AND #{cursorId} &gt; p.id))
                  </otherwise>
                </choose>
              </if>
            <choose>
              <when test="sortAsc">ORDER BY p.price ASC, p.id DESC</when>
              <when test="sortDesc">ORDER BY p.price DESC, p.id DESC</when>
              <otherwise>ORDER BY p.rank_time DESC, p.id DESC</otherwise>
            </choose>
            LIMIT #{fetch}
            </script>
            """)
    List<ProductSummaryRow> selectFeed(@Param("schoolId") Integer schoolId,
                                       @Param("categoryId") Integer categoryId,
                                       @Param("priceMin") java.math.BigDecimal priceMin,
                                       @Param("priceMax") java.math.BigDecimal priceMax,
                                       @Param("condLevels") List<Integer> condLevels,
                                       @Param("kwPattern") String kwPattern,
                                       @Param("sortAsc") boolean sortAsc,
                                       @Param("sortDesc") boolean sortDesc,
                                       @Param("cursorTime") LocalDateTime cursorTime,
                                       @Param("cursorPrice") java.math.BigDecimal cursorPrice,
                                       @Param("cursorId") Long cursorId,
                                       @Param("fetch") int fetch);

    /**
     * 搜索结果总数（API-P03 的 {@code total}）。
     *
     * <p>只有搜索接口要 total：前端要显示「找到 17 件」。信息流不要——它是无界列表，
     * COUNT 会随数据量线性变慢，而用户并不关心总共有多少件。
     */
    @Select("""
            <script>
            SELECT COUNT(*)
            FROM ct_product p
            JOIN ct_category c ON c.id = p.category_id
            WHERE p.school_id = #{schoolId}
              AND p.status = 0
              AND (p.title LIKE #{kwPattern} OR c.name LIKE #{kwPattern})
              <if test="categoryId != null">AND p.category_id = #{categoryId}</if>
            </script>
            """)
    long countSearch(@Param("schoolId") Integer schoolId,
                     @Param("categoryId") Integer categoryId,
                     @Param("kwPattern") String kwPattern);

    /** 我的发布（API-P13）。不含 DELETED，服务端不接受按 DELETED 查 */
    @Select("""
            <script>
            SELECT p.id, p.title, p.price, p.cover_url, p.status, p.view_count, p.favorite_count, p.create_time
            FROM ct_product p
            WHERE p.seller_id = #{sellerId}
              AND p.status &lt;&gt; 5
              <if test="status != null">AND p.status = #{status}</if>
              <if test="cursorTime != null">
                AND (#{cursorTime} &gt; p.create_time OR (#{cursorTime} = p.create_time AND #{cursorId} &gt; p.id))
              </if>
            ORDER BY p.create_time DESC, p.id DESC
            LIMIT #{fetch}
            </script>
            """)
    List<ProductSummaryRow> selectMine(@Param("sellerId") Long sellerId,
                                       @Param("status") Integer status,
                                       @Param("cursorTime") LocalDateTime cursorTime,
                                       @Param("cursorId") Long cursorId,
                                       @Param("fetch") int fetch);

    /**
     * 我的发布的各状态数量（API-P13 的 {@code counts}）。
     *
     * <p>用一次 GROUP BY 取全部，而不是每个 tab 各查一次 COUNT——
     * 四个 tab 就是四次往返，而这里只需要一次。
     */
    @Select("""
            SELECT status, COUNT(*) AS total
            FROM ct_product
            WHERE seller_id = #{sellerId} AND status <> 5
            GROUP BY status
            """)
    List<ProductStatusCount> countMineByStatus(@Param("sellerId") Long sellerId);

    /** {@code GROUP BY status} 的行；字段名与列别名一一对应 */
    class ProductStatusCount {
        private Integer status;
        private Long total;

        public Integer getStatus() {
            return status;
        }

        public void setStatus(Integer status) {
            this.status = status;
        }

        public Long getTotal() {
            return total;
        }

        public void setTotal(Long total) {
            this.total = total;
        }
    }

    /**
     * 一批商品当前进行中的订单号（「我的发布」里「交易中」要显示去订单的入口）。
     *
     * <p>订单模块还没落地，这条查询<b>临时归属本类</b>，OrderMapper 建好后迁走。
     * 用一次 {@code IN} 拿全部，不在列表循环里逐条查——那是最典型的 N+1。
     */
    @Select("""
            <script>
            SELECT product_id, order_no
            FROM ct_order
            WHERE product_id IN
            <foreach collection="productIds" item="pid" open="(" separator="," close=")">#{pid}</foreach>
              AND trade_status IN (0, 1, 2, 5)
            ORDER BY id DESC
            </script>
            """)
    List<ActiveOrderRow> selectActiveOrders(@Param("productIds") Collection<Long> productIds);

    /** 商品当前进行中的订单；一个商品同一时刻最多一个有效订单（唯一索引保证） */
    class ActiveOrderRow {
        private Long productId;
        private String orderNo;

        public Long getProductId() {
            return productId;
        }

        public void setProductId(Long productId) {
            this.productId = productId;
        }

        public String getOrderNo() {
            return orderNo;
        }

        public void setOrderNo(String orderNo) {
            this.orderNo = orderNo;
        }
    }

    /** 我的主页四格之一：在售商品数（status=0）。P16 overview 用。 */
    @Select("SELECT COUNT(*) FROM ct_product WHERE seller_id = #{uid} AND status = 0")
    long countOnSale(@Param("uid") Long uid);
}
