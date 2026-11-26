package com.campusmarket.app.module.market.product;

import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.web.cursor.CursorCodec;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 收藏与分享（API-P06/P07/P08）。
 *
 * <p>为什么和 {@link ProductService} 分开：这两个功能改的是 {@code ct_favorite} 与
 * {@code ct_product_share}，而商品发布改的是 {@code ct_product}。按「一个 Service 只写一张主表」
 * 划分，事务边界与索引影响范围都更清楚。
 *
 * <p><b>收藏表同时是降价订阅表</b>（{@code ct_favorite} 上有 {@code alert_base_price}），
 * 所以取消收藏就是退订，不需要额外的订阅记录——这是数据库设计阶段就定下来的（05 说明书 §3.6）。
 */
@Service
public class FavoriteService {

    private static final Logger log = LoggerFactory.getLogger(FavoriteService.class);

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;

    private static final DateTimeFormatter CURSOR_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 分享渠道，与 {@code ct_product_share.channel} 的取值一致 */
    private static final Set<String> CHANNELS = Set.of("FRIEND", "TIMELINE", "COPY_LINK");

    private final FavoriteMapper favoriteMapper;
    private final ProductMapper productMapper;
    private final ProductShareMapper productShareMapper;
    private final ConfigService configService;
    private final CursorCodec cursorCodec;

    public FavoriteService(FavoriteMapper favoriteMapper,
                           ProductMapper productMapper,
                           ProductShareMapper productShareMapper,
                           ConfigService configService,
                           CursorCodec cursorCodec) {
        this.favoriteMapper = favoriteMapper;
        this.productMapper = productMapper;
        this.productShareMapper = productShareMapper;
        this.configService = configService;
        this.cursorCodec = cursorCodec;
    }

    // ================================================================ 收藏

    /**
     * 收藏 / 取消收藏（API-P06）。
     *
     * <p>幂等：重复收藏由 {@code uk_user_product} 唯一键吃掉（{@code INSERT IGNORE}），
     * 重复取消影响 0 行。两种情况都返回当前真实状态，前端不必自己推算。
     *
     * <p>{@code favoriteCount} 用 {@code COUNT(*)} 现算而不是读 {@code ct_product.favorite_count}：
     * 冗余列在并发收藏时可能短暂偏一两个，而这个值要直接显示给用户点完按钮的结果，
     * 显示「收藏成功，6 人收藏」但刷新变 5 人会让人以为收藏丢了。
     */
    @Transactional
    public ProductVO.FavoriteResult favorite(Long uid, Long productId, boolean on) {
        Product header = requireVisibleProduct(productId);

        if (on) {
            // 收藏时把当前价记下来：降价提醒要拿它做基准（{@code price_on_favorite}）
            Product full = productMapper.selectById(header.getId());
            int inserted = favoriteMapper.insertIgnore(uid, productId, full.getPrice());
            if (inserted > 0) {
                productMapper.adjustFavoriteCount(productId, 1);
            }
        } else {
            int deleted = favoriteMapper.delete(uid, productId);
            if (deleted > 0) {
                // 删行即退订降价提醒，不需要再动别的表
                productMapper.adjustFavoriteCount(productId, -1);
            }
        }

        int count = favoriteMapper.countByProduct(productId);
        return new ProductVO.FavoriteResult(on, count);
    }

    /** 我的收藏（API-P07）。游标按收藏时间倒序，跨校可见（用户可能切过校） */
    public ProductVO.FavoriteListResult myFavorites(Long uid, String cursor, Integer limit) {
        int size = normalizeLimit(limit);

        Map<String, String> payload = cursorCodec.decode(cursor);
        LocalDateTime cursorTime = null;
        Long cursorId = null;
        if (!payload.isEmpty()) {
            cursorTime = parseCursorTime(payload.get("t"));
            cursorId = parseCursorLong(payload.get("i"));
        }

        List<ProductSummaryRow> rows = favoriteMapper.selectMyFavorites(uid, cursorTime, cursorId, size + 1);
        boolean hasMore = rows.size() > size;
        List<ProductSummaryRow> page = hasMore ? rows.subList(0, size) : rows;

        List<ProductVO.FavoriteItem> items = page.stream()
                .map(row -> {
                    ProductEnums.Status status = ProductEnums.Status.of(row.getStatus());
                    boolean invalid = status != ProductEnums.Status.ON_SALE;
                    return new ProductVO.FavoriteItem(
                            String.valueOf(row.getId()),
                            row.getTitle(),
                            row.getPrice(),
                            row.getPriceOnFavorite(),
                            row.getCoverUrl(),
                            status.name(),
                            row.getCondLevel(),
                            invalid,
                            // 失效原因直接给可读文案，前端置灰后在卡片上显示，不用自己拼
                            invalid ? (status.buyBlockedReason() == null ? "已失效" : status.buyBlockedReason()) : null,
                            row.getFavoritedAt());
                })
                .toList();

        String nextCursor = null;
        if (hasMore && !page.isEmpty()) {
            ProductSummaryRow last = page.get(page.size() - 1);
            Map<String, String> next = new java.util.LinkedHashMap<>();
            next.put("t", last.getFavoritedAt() == null ? "" : last.getFavoritedAt().format(CURSOR_TIME));
            next.put("i", String.valueOf(last.getId()));
            nextCursor = cursorCodec.encode(next);
        }
        return new ProductVO.FavoriteListResult(items, nextCursor, hasMore);
    }

    // ================================================================ 分享

    /**
     * 分享记录与曝光加权（API-P08）。
     *
     * <p><b>超限不报错</b>：返回 {@code code=0} + {@code boosted=false}。用户刚把商品分享到
     * 班级群，你跟他说「今天分享次数用完了」只会让他觉得白干了；他真正关心的是「分享成功了」。
     *
     * <p>两条限次规则来自 PRD D 方案：
     * <ul>
     *   <li><b>同一商品只加权一次</b>（不是每天一次）——否则卖家找十个同学各分享一次就能买到置顶</li>
     *   <li>同一用户每天最多 {@code mk.share.daily.limit}（默认 3）次有效分享</li>
     * </ul>
     * 加权幅度与累计上限走 {@code mk.share.boost.hours} / {@code mk.share.boost.cap.hours}。
     */
    @Transactional
    public ProductVO.ShareResult share(Long uid, Long productId, String channelParam) {
        Product header = requireVisibleProduct(productId);
        if (header.statusEnum() != ProductEnums.Status.ON_SALE) {
            // 已售出/下架的商品分享出去也点不进去，直接按商品不存在处理
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }

        String channel = normalizeChannel(channelParam);
        int dailyLimit = configService.getInt("mk.share.daily.limit", 3);
        int boostHours = configService.getInt("mk.share.boost.hours", 24);
        int capHours = configService.getInt("mk.share.boost.cap.hours", 48);

        int usedToday = productShareMapper.countTodayByUser(uid);
        boolean alreadyBoosted = productShareMapper.countByProduct(productId) > 0;

        if (usedToday >= dailyLimit || alreadyBoosted) {
            // 仍然记一条分享（用于「这个人今天确实分享过」的埋点），但不加权
            LocalDateTime noBoost = null;
            productShareMapper.insert(productId, uid, channel, noBoost);
            log.info("分享未加权 uid={} pid={} usedToday={} alreadyBoosted={}",
                    uid, productId, usedToday, alreadyBoosted);
            return new ProductVO.ShareResult(false, null, Math.max(0, dailyLimit - usedToday - 1));
        }

        LocalDateTime expectedUntil = LocalDateTime.now().plusHours(boostHours);
        productShareMapper.insert(productId, uid, channel, expectedUntil);
        productMapper.applyShareBoost(productId, boostHours, capHours);

        // 回读真实 rank_time：加权受「累计上限」截断，未必到 now + boostHours
        LocalDateTime actualUntil = productMapper.selectRankTime(productId);
        log.info("分享加权 uid={} pid={} boostUntil={}", uid, productId, actualUntil);
        return new ProductVO.ShareResult(true, actualUntil, Math.max(0, dailyLimit - usedToday - 1));
    }

    // ================================================================ 内部

    /** 商品必须存在且未被删除/违规；下架与售出仍然可收藏（用户想等它重新上架） */
    private Product requireVisibleProduct(Long productId) {
        Product header = productMapper.selectHeader(productId);
        if (header == null) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        ProductEnums.Status status = header.statusEnum();
        if (status == ProductEnums.Status.DELETED || status == ProductEnums.Status.VIOLATED) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        return header;
    }

    private String normalizeChannel(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.paramInvalid("请指定分享渠道");
        }
        String channel = raw.trim().toUpperCase(Locale.ROOT);
        if (!CHANNELS.contains(channel)) {
            throw BizException.paramInvalid("分享渠道不合法");
        }
        return channel;
    }

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private LocalDateTime parseCursorTime(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.paramInvalid("分页游标已失效，请刷新列表");
        }
        try {
            return LocalDateTime.parse(raw, CURSOR_TIME);
        } catch (RuntimeException e) {
            throw BizException.paramInvalid("分页游标已失效，请刷新列表");
        }
    }

    private Long parseCursorLong(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.paramInvalid("分页游标已失效，请刷新列表");
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw BizException.paramInvalid("分页游标已失效，请刷新列表");
        }
    }
}
