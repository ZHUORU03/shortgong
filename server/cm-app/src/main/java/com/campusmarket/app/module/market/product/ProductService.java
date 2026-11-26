package com.campusmarket.app.module.market.product;

import com.campusmarket.app.config.AsyncConfig;
import com.campusmarket.app.module.system.category.CategoryMapper;
import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.support.content.ContentGuard;
import com.campusmarket.app.support.crypto.ContactCipher;
import com.campusmarket.app.support.ratelimit.RateLimiter;
import com.campusmarket.app.web.cursor.CursorCodec;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.regex.Pattern;

/**
 * 商品域：发布、编辑、上下架、删除、列表、搜索、详情、联系方式。
 *
 * <p>这个类承载了接口说明书 §4.3 的 P02–P05、P09–P13。放在一个类里是有意的：
 * 「商品能不能被编辑」「降价后能不能上首页」这类规则彼此纠缠，拆到多个 Service 后
 * 每条规则都要跨文件确认，反而更容易漏。收藏与分享在 {@code FavoriteService}（它们的表是另一组）。
 *
 * <p>三条贯穿全类的纪律：
 * <ol>
 *   <li><b>{@code schoolId} 只从 token 取</b>，请求体里传了也忽略——这是数据边界（BR-07）。</li>
 *   <li><b>价格下限每次都要现算</b>（{@link ConfigService#minProductPrice}），不能缓存到字段：
 *       运营改了费率后，老商品的下单也要按新下限校验（接口说明书 §4.3 P09 最后一条）。</li>
 *   <li><b>状态变更一律 CAS</b>（{@code WHERE status = ?}），影响 0 行就回 {@code 3002}。
 *       「先查状态再 UPDATE」在并发下会双写成功，这是订单重复确认的经典成因。</li>
 * </ol>
 */
@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    /** 图片必须是本系统上传的（防外链与 javascript: 伪协议） */
    private static final String UPLOAD_PREFIX = "/mk/upload/";

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;
    private static final int MAX_TITLE = 40;
    private static final int MAX_DESCRIPTION = 1000;
    private static final int MIN_DESCRIPTION = 10;
    private static final int MAX_MEET_PLACE = 50;

    /** 游标时间格式，与 {@code CursorCodec} 的 payload 保持一致 */
    private static final DateTimeFormatter CURSOR_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 手机号：大陆 11 位。宽松到座机会让「1234」这种无效联系方式入库，买家白跑一趟 */
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");

    /** 浏览数去重键的存活时间；30 分钟内同一用户重复进入详情只算一次 */
    private static final Duration VIEW_DEDUP_TTL = Duration.ofMinutes(30);

    private final ProductMapper productMapper;
    private final ProductImageMapper productImageMapper;
    private final FavoriteMapper favoriteMapper;
    private final CategoryMapper categoryMapper;
    private final com.campusmarket.app.module.system.user.UserMapper userMapper;
    private final ConfigService configService;
    private final RateLimiter rateLimiter;
    private final ContentGuard contentGuard;
    private final ContactCipher contactCipher;
    private final CursorCodec cursorCodec;
    private final StringRedisTemplate redis;
    private final Executor bizExecutor;
    private final com.campusmarket.app.module.trade.auth.TransferAuthService transferAuthService;

    public ProductService(ProductMapper productMapper,
                          ProductImageMapper productImageMapper,
                          FavoriteMapper favoriteMapper,
                          CategoryMapper categoryMapper,
                          com.campusmarket.app.module.system.user.UserMapper userMapper,
                          ConfigService configService,
                          RateLimiter rateLimiter,
                          ContentGuard contentGuard,
                          ContactCipher contactCipher,
                          CursorCodec cursorCodec,
                          StringRedisTemplate redis,
                          @Qualifier(AsyncConfig.BIZ_EXECUTOR) Executor bizExecutor,
                          com.campusmarket.app.module.trade.auth.TransferAuthService transferAuthService) {
        this.productMapper = productMapper;
        this.productImageMapper = productImageMapper;
        this.favoriteMapper = favoriteMapper;
        this.categoryMapper = categoryMapper;
        this.userMapper = userMapper;
        this.configService = configService;
        this.rateLimiter = rateLimiter;
        this.contentGuard = contentGuard;
        this.contactCipher = contactCipher;
        this.cursorCodec = cursorCodec;
        this.redis = redis;
        this.bizExecutor = bizExecutor;
        this.transferAuthService = transferAuthService;
    }

    // ================================================================== 发布

    /**
     * 发布商品（API-P09）。
     *
     * <p>执行顺序：校验 → 机审 → 每日配额 → 落库。配额放在机审之后，
     * 是为了让「被违禁词拦下」的请求不消耗当天 10 条额度——用户改完再发不该被卡。
     */
    @Transactional
    public ProductVO.CreateResult create(Long sellerId, Integer tokenSchoolId, ProductRequest request) {
        int schoolId = requireSchoolId(tokenSchoolId);
        requirePhone(sellerId);
        // 发布前强门槛：未完成微信免确认收款授权不允许发布（支付未启用的开发环境自动放行）
        transferAuthService.requireAuthorized(sellerId);

        Validated v = validate(request, true);

        contentGuard.assertClean(v.title, v.description, v.meetPlace, v.wechat, v.qq);

        int dailyLimit = configService.getInt("mk.product.daily.limit", 10);
        if (!rateLimiter.tryAcquire(sellerId, RateLimiter.SCENE_PRODUCT_PUBLISH, dailyLimit)) {
            throw new BizException(ErrorCode.RATE_LIMITED,
                    "今天已发布 " + dailyLimit + " 件，明天再来");
        }

        LocalDateTime now = LocalDateTime.now();
        Product product = new Product();
        product.setSchoolId(schoolId);
        product.setSellerId(sellerId);
        applyValidated(product, v);
        product.setCoverUrl(v.imageUrls.get(0));
        product.setImageCount(v.imageUrls.size());
        product.setStatus(ProductEnums.Status.ON_SALE.code());
        product.setRankTime(now);
        product.setOnsaleTime(now);
        product.setViewCount(0);
        product.setFavoriteCount(0);

        productMapper.insert(product);
        insertImages(product.getId(), v.imageUrls);

        log.info("商品发布 uid={} pid={} school={} price={}", sellerId, product.getId(), schoolId, v.price);
        return new ProductVO.CreateResult(String.valueOf(product.getId()),
                ProductEnums.Status.ON_SALE.name(), now);
    }

    /**
     * 编辑商品（API-P10）。仅 {@code ON_SALE} / {@code OFF_SHELF} 可编辑。
     *
     * <p>{@code images == null} 视为「不改图片」（契约：缺省视为不变）；
     * 传了数组则**全量覆盖**，包含顺序。
     */
    @Transactional
    public void update(Long sellerId, Long productId, ProductRequest request) {
        Product existing = requireOwnProduct(sellerId, productId);

        ProductEnums.Status status = existing.statusEnum();
        if (status != ProductEnums.Status.ON_SALE && status != ProductEnums.Status.OFF_SHELF) {
            throw new BizException(ErrorCode.PRODUCT_EDIT_FORBIDDEN);
        }

        // 编辑同样过机审：改标题塞违禁词是最常见的绕过方式
        Validated v = validate(request, false);
        contentGuard.assertClean(v.title, v.description, v.meetPlace, v.wechat, v.qq);

        Product update = new Product();
        update.setId(existing.getId());
        update.setSellerId(sellerId);
        applyValidated(update, v);

        if (v.imageUrls.isEmpty()) {
            // 没传图片：保留原封面与数量，避免 updateContent 把 cover_url 清空
            update.setCoverUrl(existing.getCoverUrl());
            update.setImageCount(existing.getImageCount());
        } else {
            update.setCoverUrl(v.imageUrls.get(0));
            update.setImageCount(v.imageUrls.size());
        }

        productMapper.updateContent(update);

        if (!v.imageUrls.isEmpty()) {
            productImageMapper.deleteByProductId(productId);
            insertImages(productId, v.imageUrls);
        }
        log.info("商品编辑 uid={} pid={} price={}", sellerId, productId, v.price);
    }

    // ============================================================ 上下架/删除

    /**
     * 上架（API-P11）。{@code OFF_SHELF → ON_SALE}，并在上架时重新校验价格下限：
     * 运营可能在下架期间调高了最低可售价，老商品原价已经不合格。
     */
    public ProductVO.StatusResult onShelf(Long sellerId, Long productId) {
        Product existing = requireOwnProduct(sellerId, productId);
        if (existing.statusEnum() != ProductEnums.Status.OFF_SHELF) {
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL, "只有已下架的商品可以重新上架");
        }
        assertPriceAtLeastMin(existing.getPrice());

        if (productMapper.casOnShelf(productId, sellerId) == 0) {
            // 走到这里说明并发下已被别的请求改过（例如同时删除）
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL, "商品状态已变化，请刷新");
        }
        return new ProductVO.StatusResult(ProductEnums.Status.ON_SALE.name(),
                ProductEnums.Status.ON_SALE.label());
    }

    public ProductVO.StatusResult offShelf(Long sellerId, Long productId) {
        Product existing = requireOwnProduct(sellerId, productId);
        if (existing.statusEnum() != ProductEnums.Status.ON_SALE) {
            // 交易中/已售出不允许下架：订单已经锁定了这件商品
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL, "当前状态不能下架");
        }
        if (productMapper.casOffShelf(productId, sellerId) == 0) {
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL, "商品状态已变化，请刷新");
        }
        return new ProductVO.StatusResult(ProductEnums.Status.OFF_SHELF.name(),
                ProductEnums.Status.OFF_SHELF.label());
    }

    /** 删除（API-P12）：逻辑删除。交易中/已售出拒绝，否则历史订单会指向一个「不存在」的商品 */
    public void delete(Long sellerId, Long productId) {
        Product existing = requireOwnProduct(sellerId, productId);
        ProductEnums.Status status = existing.statusEnum();
        if (status == ProductEnums.Status.TRADING || status == ProductEnums.Status.SOLD) {
            throw new BizException(ErrorCode.PRODUCT_DELETE_FORBIDDEN);
        }
        if (productMapper.softDelete(productId, sellerId) == 0) {
            throw new BizException(ErrorCode.ORDER_STATUS_ILLEGAL, "商品状态已变化，请刷新");
        }
        log.info("商品删除 uid={} pid={}", sellerId, productId);
    }

    // ============================================================== 我的发布

    /**
     * 我的发布（API-P13）。
     *
     * <p>{@code actions} 由服务端算，前端不再判断状态机。注意这里<b>不给「交易中」返回
     * OFF_SHELF</b>：接口文档 §4.3 的示例里写了 {@code ["VIEW_ORDER","OFF_SHELF"]}，
     * 但同一份文档的 P11 明确「TRADING/SOLD 不可下架（3002）」，示例与规则冲突。
     * 这里以状态机为准，示例作为笔误处理（已记入偏差表）。
     */
    public ProductVO.MineResult mine(Long sellerId, String statusParam, String cursor, Integer limit) {
        int size = normalizeLimit(limit);
        Integer status = parseMineStatus(statusParam);

        Map<String, String> payload = cursorCodec.decode(cursor);
        LocalDateTime cursorTime = null;
        Long cursorId = null;
        if (!payload.isEmpty()) {
            cursorTime = parseCursorTime(payload.get("t"));
            cursorId = parseCursorLong(payload.get("i"));
        }

        List<ProductSummaryRow> rows = productMapper.selectMine(sellerId, status, cursorTime, cursorId, size + 1);

        boolean hasMore = rows.size() > size;
        List<ProductSummaryRow> page = hasMore ? rows.subList(0, size) : rows;

        Map<Long, String> orderNos = loadActiveOrderNos(page);
        List<ProductVO.MineItem> items = new ArrayList<>(page.size());
        for (ProductSummaryRow row : page) {
            ProductEnums.Status st = ProductEnums.Status.of(row.getStatus());
            items.add(new ProductVO.MineItem(
                    String.valueOf(row.getId()),
                    row.getTitle(),
                    row.getPrice(),
                    row.getCoverUrl(),
                    st.name(),
                    st.label(),
                    intOf(row.getViewCount()),
                    intOf(row.getFavoriteCount()),
                    actionsOf(st),
                    st == ProductEnums.Status.TRADING ? orderNos.get(row.getId()) : null));
        }

        String nextCursor = hasMore && !page.isEmpty() ? encodeMineCursor(page.get(page.size() - 1)) : null;

        return new ProductVO.MineResult(items, countsOf(sellerId), nextCursor, hasMore);
    }

    // ============================================================ 列表与搜索

    /**
     * 商品列表（API-P02 首页 / 分类页）。
     *
     * <p>未选校直接 {@code 1007}——首页的内容范围必须由学校决定，
     * 返回全库商品会让用户看到外地的东西。
     */
    public ProductVO.FeedResult feed(Integer tokenSchoolId, Long uid, Integer categoryId,
                                     String sortParam, String priceMin, String priceMax,
                                     String condLevels, String cursor, Integer limit) {
        int schoolId = requireSchoolId(tokenSchoolId);
        int size = normalizeLimit(limit);
        ProductEnums.Sort sort = ProductEnums.Sort.parse(sortParam);

        Query q = buildQuery(sort, priceMin, priceMax, condLevels, cursor, size);
        List<ProductSummaryRow> rows = productMapper.selectFeed(schoolId, categoryId,
                q.priceMin, q.priceMax, q.condLevels, null,
                sort == ProductEnums.Sort.PRICE_ASC, sort == ProductEnums.Sort.PRICE_DESC,
                q.cursorTime, q.cursorPrice, q.cursorId, size + 1);

        boolean hasMore = rows.size() > size;
        List<ProductSummaryRow> page = hasMore ? rows.subList(0, size) : rows;

        Set<Long> favorites = loadFavoritedIds(uid, page);
        List<ProductVO.ListItem> items = page.stream().map(r -> toListItem(r, favorites)).toList();

        String nextCursor = hasMore && !page.isEmpty()
                ? encodeFeedCursor(page.get(page.size() - 1), sort)
                : null;
        return new ProductVO.FeedResult(items, nextCursor, hasMore);
    }

    /**
     * 搜索（API-P03）。
     *
     * <p>{@code suggestWanted}：无结果时为 true，前端据此展示「发布求购」入口（FR-303）。
     * 「无结果」按**整个关键词**判定，即第一页就是空——翻到最后一页空不代表搜索无结果。
     */
    public ProductVO.SearchResult search(Integer tokenSchoolId, Long uid, String kw, Integer categoryId,
                                         String sortParam, String priceMin, String priceMax,
                                         String condLevels, String cursor, Integer limit) {
        int schoolId = requireSchoolId(tokenSchoolId);
        String keyword = normalizeKeyword(kw);
        int size = normalizeLimit(limit);
        ProductEnums.Sort sort = ProductEnums.Sort.parse(sortParam);

        Query q = buildQuery(sort, priceMin, priceMax, condLevels, cursor, size);
        String pattern = likePattern(keyword);

        List<ProductSummaryRow> rows = productMapper.selectFeed(schoolId, categoryId,
                q.priceMin, q.priceMax, q.condLevels, pattern,
                sort == ProductEnums.Sort.PRICE_ASC, sort == ProductEnums.Sort.PRICE_DESC,
                q.cursorTime, q.cursorPrice, q.cursorId, size + 1);

        boolean hasMore = rows.size() > size;
        List<ProductSummaryRow> page = hasMore ? rows.subList(0, size) : rows;

        Set<Long> favorites = loadFavoritedIds(uid, page);
        List<ProductVO.ListItem> items = page.stream().map(r -> toListItem(r, favorites)).toList();

        long totalCount = productMapper.countSearch(schoolId, categoryId, pattern);
        // 转 int：全局把 Long.TYPE 序列化成字符串，total 必须是数字
        int total = totalCount > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) totalCount;
        String nextCursor = hasMore && !page.isEmpty()
                ? encodeFeedCursor(page.get(page.size() - 1), sort)
                : null;

        return new ProductVO.SearchResult(items, nextCursor, hasMore, keyword, total,
                items.isEmpty() && !hasMore);
    }

    // ================================================================ 详情

    /**
     * 商品详情（API-P04）。**免鉴权但可个性化**：带 token 才有 {@code isFavorite} 与
     * {@code crossSchool} 的意义。
     *
     * <p>浏览数是旁路异步：Redis 30 分钟内去重，命中才 +1，且**不阻塞响应**。
     * 未登录不计——匿名访问无法去重，直接计数会被爬虫刷到数字失真（已记入偏差表）。
     */
    public ProductVO.Detail detail(Long uid, Integer tokenSchoolId, Long productId) {
        ProductDetailRow row = productMapper.selectDetail(productId);
        if (row == null) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        ProductEnums.Status status = ProductEnums.Status.of(row.getStatus());
        if (status == ProductEnums.Status.DELETED || status == ProductEnums.Status.VIOLATED) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }

        boolean isOwner = uid != null && uid.equals(row.getSellerId());
        boolean isFavorite = uid != null && favoriteMapper.exists(uid, productId) > 0;

        List<ProductVO.ImageItem> images = productImageMapper.selectByProductId(productId).stream()
                .map(img -> new ProductVO.ImageItem(img.getUrl(), img.getThumbUrl(), img.getWidth(), img.getHeight()))
                .toList();

        ProductEnums.Cond cond = ProductEnums.Cond.of(row.getCondLevel());
        ProductEnums.Delivery delivery = ProductEnums.Delivery.of(row.getDeliveryType());

        recordView(productId, uid);

        return new ProductVO.Detail(
                String.valueOf(row.getId()),
                row.getTitle(),
                row.getDescription(),
                row.getPrice(),
                displayOrigPrice(row.getOrigPrice(), row.getPrice()),
                cond.name(),
                cond.label(),
                row.getCategoryId(),
                row.getCategoryName(),
                images,
                delivery.name(),
                delivery.label(),
                blankToNull(row.getMeetPlace()),
                status.name(),
                status.label(),
                intOf(row.getViewCount()),
                intOf(row.getFavoriteCount()),
                isFavorite,
                isOwner,
                new ProductVO.SchoolBrief(row.getSchoolId(), row.getSchoolName(), row.getSchoolShortName()),
                tokenSchoolId != null && !tokenSchoolId.equals(row.getSchoolId()),
                new ProductVO.SellerBrief(
                        String.valueOf(row.getSellerId()),
                        blankToNull(row.getSellerNickname()),
                        blankToNull(row.getSellerAvatar()),
                        row.getSellerSchoolName(),
                        row.getSellerJoinedAt() == null ? null : row.getSellerJoinedAt().toLocalDate(),
                        intOf(row.getSoldCount())),
                row.getCreateTime(),
                status.buyBlockedReason());
    }

    /**
     * 查看卖家联系方式（API-P05）。**唯一能拿到商品联系方式的接口**。
     *
     * <p>频控 20 次/日（{@code mk.product.contact.daily.limit}，比求购宽松，因为详情页是高频页）。
     * 计数在解密之前做——失败的请求也该计入配额，否则可以靠异常绕过额度。
     */
    public ProductVO.Contact contact(Long uid, Long productId) {
        Product header = productMapper.selectHeader(productId);
        if (header == null) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        if (header.getSellerId() != null && header.getSellerId().equals(uid)) {
            // 自己的商品不该消耗额度，也不该返回「不能查看自己」
            throw new BizException(ErrorCode.PRODUCT_OWN, "这是你自己发布的商品");
        }
        if (header.statusEnum() != ProductEnums.Status.ON_SALE) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }

        int dailyLimit = configService.getInt("mk.product.contact.daily.limit", 20);
        if (!rateLimiter.tryAcquire(uid, RateLimiter.SCENE_PRODUCT_CONTACT, dailyLimit)) {
            throw new BizException(ErrorCode.RATE_LIMITED,
                    "今日查看联系方式次数已用完（每天 " + dailyLimit + " 次）");
        }

        Product full = productMapper.selectById(productId);
        String phone = null;
        if (full.getContactPhoneCipher() != null) {
            try {
                phone = contactCipher.decrypt(full.getContactPhoneCipher());
            } catch (IllegalStateException e) {
                // 密钥轮换导致解不开：不能把异常冒给用户，也不能返回空串当「没填」
                log.error("商品联系方式解密失败 pid={}", productId, e);
            }
        }
        return new ProductVO.Contact(phone,
                blankToNull(full.getContactWechat()),
                blankToNull(full.getContactQq()));
    }

    // ============================================================== 内部：校验

    /**
     * 校验并归一化请求。
     *
     * @param isCreate 发布时图片必填；编辑时 {@code images == null} 合法（表示不改）
     */
    private Validated validate(ProductRequest request, boolean isCreate) {
        if (request == null) {
            throw BizException.paramInvalid("请求内容为空");
        }

        String title = trimToNull(request.title());
        if (title == null) {
            throw BizException.paramInvalid("请填写标题");
        }
        if (charCount(title) < 2 || charCount(title) > MAX_TITLE) {
            throw BizException.paramInvalid("标题需 2-" + MAX_TITLE + " 个字");
        }

        String description = trimToNull(request.description());
        if (description == null) {
            throw BizException.paramInvalid("请填写描述");
        }
        if (charCount(description) < MIN_DESCRIPTION || charCount(description) > MAX_DESCRIPTION) {
            throw BizException.paramInvalid("描述需 " + MIN_DESCRIPTION + "-" + MAX_DESCRIPTION + " 个字");
        }

        if (request.categoryId() == null) {
            throw BizException.paramInvalid("请选择分类");
        }
        if (categoryMapper.countActiveById(request.categoryId()) == 0) {
            throw new BizException(ErrorCode.CATEGORY_NOT_FOUND);
        }

        ProductEnums.Cond cond = ProductEnums.Cond.parse(request.condLevel());
        if (cond == null) {
            throw BizException.paramInvalid("请选择成色");
        }

        BigDecimal price = parseMoney(request.price(), "售价");
        assertPriceAtLeastMin(price);

        BigDecimal origPrice = parseMoney(request.origPrice(), "购入价");
        if (origPrice != null && origPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw BizException.paramInvalid("购入价需大于 0");
        }

        ProductEnums.Delivery delivery = ProductEnums.Delivery.parse(request.deliveryType());
        if (delivery == null) {
            throw BizException.paramInvalid("请选择交付方式");
        }

        String meetPlace = trimToNull(request.meetPlace());
        if (delivery == ProductEnums.Delivery.MEET && meetPlace == null) {
            throw BizException.paramInvalid("选择面交时请填写约见地点");
        }
        if (meetPlace != null && charCount(meetPlace) > MAX_MEET_PLACE) {
            throw BizException.paramInvalid("约见地点最多 " + MAX_MEET_PLACE + " 个字");
        }

        List<String> imageUrls = normalizeImages(request.images(), isCreate);

        ContactRequest contact = request.contact();
        if (contact == null) {
            throw BizException.paramInvalid("请至少填写一种联系方式");
        }
        String phone = trimToNull(contact.phone());
        String wechat = trimToNull(contact.wechat());
        String qq = trimToNull(contact.qq());
        if (phone == null && wechat == null && qq == null) {
            throw BizException.paramInvalid("请至少填写一种联系方式");
        }
        if (phone != null && !PHONE.matcher(phone).matches()) {
            throw BizException.paramInvalid("请填写正确的 11 位手机号");
        }
        if (wechat != null && charCount(wechat) > 64) {
            throw BizException.paramInvalid("微信号过长");
        }
        if (qq != null && !qq.matches("^\\d{5,12}$")) {
            throw BizException.paramInvalid("请填写正确的 QQ 号");
        }

        return new Validated(title, description, request.categoryId(), cond, price, origPrice,
                delivery, meetPlace, imageUrls, phone, wechat, qq);
    }

    /** 图片 URL 归一化：去重、校验前缀、数量上下限；编辑时允许空数组表示「不改」 */
    private List<String> normalizeImages(List<String> raw, boolean isCreate) {
        if (raw == null) {
            if (isCreate) {
                throw new BizException(ErrorCode.PRODUCT_IMAGE_INVALID, "请上传 1-9 张图片");
            }
            return List.of();
        }
        if (raw.isEmpty()) {
            if (isCreate) {
                throw new BizException(ErrorCode.PRODUCT_IMAGE_INVALID, "请上传 1-9 张图片");
            }
            return List.of();
        }

        int maxImages = configService.getInt("mk.product.max.images", 9);
        List<String> cleaned = new ArrayList<>(raw.size());
        Set<String> seen = new HashSet<>();
        for (String url : raw) {
            String trimmed = trimToNull(url);
            if (trimmed == null) {
                continue;
            }
            if (!isUploadUrl(trimmed)) {
                throw BizException.paramInvalid("图片地址不合法，请重新上传");
            }
            if (seen.add(trimmed)) {
                cleaned.add(trimmed);
            }
        }
        if (cleaned.isEmpty()) {
            throw new BizException(ErrorCode.PRODUCT_IMAGE_INVALID, "请上传 1-" + maxImages + " 张图片");
        }
        if (cleaned.size() > maxImages) {
            throw new BizException(ErrorCode.PRODUCT_IMAGE_INVALID, "最多上传 " + maxImages + " 张图片");
        }
        return cleaned;
    }

    /** 必须来自本系统上传目录，且不含路径穿越 */
    private boolean isUploadUrl(String url) {
        return url.startsWith(UPLOAD_PREFIX) && !url.contains("..") && url.length() <= 255;
    }

    /**
     * 价格下限校验。低于下限时把 {@code minPrice} 放进 {@code data}，
     * 前端可以直接把输入框改成这个值，不必自己算。
     */
    private void assertPriceAtLeastMin(BigDecimal price) {
        if (price == null) {
            throw BizException.paramInvalid("请填写售价");
        }
        if (price.compareTo(BigDecimal.ZERO) <= 0) {
            throw BizException.paramInvalid("售价需大于 0");
        }
        BigDecimal min = configService.minProductPrice();
        if (price.compareTo(min) < 0) {
            throw BizException.withPayload(ErrorCode.PRODUCT_PRICE_TOO_LOW,
                    "售价不能低于 ¥" + min.toPlainString(),
                    Map.of("minPrice", min.toPlainString()));
        }
    }

    private void applyValidated(Product product, Validated v) {
        product.setTitle(v.title);
        product.setDescription(v.description);
        product.setCategoryId(v.categoryId);
        product.setCondLevel(v.cond.code());
        product.setPrice(v.price);
        product.setOrigPrice(v.origPrice);
        product.setDeliveryType(v.delivery.code());
        product.setMeetPlace(v.meetPlace == null ? "" : v.meetPlace);
        product.setContactPhoneCipher(contactCipher.encrypt(v.phone));
        product.setContactPhoneTail(ContactCipher.tailOf(v.phone));
        product.setContactWechat(v.wechat == null ? "" : v.wechat);
        product.setContactQq(v.qq == null ? "" : v.qq);
        // cover_url / image_count 不在这里设：编辑时 images 可能为空（表示不改），
        // 在这里设会把封面清空。由调用方在 create 与 update 里分别显式赋值。
    }

    private void insertImages(Long productId, List<String> urls) {
        if (urls.isEmpty()) {
            return;
        }
        List<ProductImage> images = new ArrayList<>(urls.size());
        for (int i = 0; i < urls.size(); i++) {
            ProductImage image = new ProductImage();
            image.setProductId(productId);
            image.setUrl(urls.get(i));
            image.setThumbUrl(thumbUrlOf(urls.get(i)));
            image.setSort(i);
            images.add(image);
        }
        productImageMapper.insertBatch(images);
    }

    /**
     * 由主图 URL 推缩略图 URL（{@code a1b2.jpg → a1b2_s.jpg}）。
     *
     * <p>依赖上传接口的命名约定。之所以不要求前端把 thumbUrl 也传上来：
     * 契约（§4.3 P09）里 {@code images} 就是 {@code string[]}，多传一个对象数组
     * 会打破已经对齐的 openapi 契约。约定写在 {@code UploadService} 里，两边同步改。
     */
    private static String thumbUrlOf(String url) {
        int dot = url.lastIndexOf('.');
        return dot < 0 ? url : url.substring(0, dot) + "_s" + url.substring(dot);
    }

    // ============================================================ 内部：查询辅助

    private int requireSchoolId(Integer tokenSchoolId) {
        if (tokenSchoolId == null || tokenSchoolId <= 0) {
            throw new BizException(ErrorCode.SCHOOL_NOT_SELECTED);
        }
        return tokenSchoolId;
    }

    /** v1.3 真用户门槛：发布商品必须已绑手机号（1108），与下单口径一致 */
    private void requirePhone(Long uid) {
        String phoneHash = userMapper.selectPhoneHash(uid);
        if (phoneHash == null || phoneHash.isBlank()) {
            throw new BizException(ErrorCode.PHONE_REQUIRED);
        }
    }

    private Product requireOwnProduct(Long sellerId, Long productId) {
        Product product = productMapper.selectHeader(productId);
        if (product == null) {
            throw new BizException(ErrorCode.PRODUCT_NOT_FOUND);
        }
        if (!Objects.equals(product.getSellerId(), sellerId)) {
            // 不区分「不存在」与「不是你的」会让接口变成枚举他人商品 id 的工具，
            // 但编辑/删除这类操作必须给出明确原因，否则用户以为按钮坏了
            throw new BizException(ErrorCode.FORBIDDEN, "只能管理自己发布的商品");
        }
        return product;
    }

    private Set<Long> loadFavoritedIds(Long uid, List<ProductSummaryRow> rows) {
        if (uid == null || rows.isEmpty()) {
            return Set.of();
        }
        List<Long> ids = rows.stream().map(ProductSummaryRow::getId).toList();
        return new HashSet<>(favoriteMapper.selectFavoritedIds(uid, ids));
    }

    private Map<Long, String> loadActiveOrderNos(List<ProductSummaryRow> rows) {
        if (rows.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = rows.stream().map(ProductSummaryRow::getId).toList();
        List<ProductMapper.ActiveOrderRow> orders = productMapper.selectActiveOrders(ids);
        Map<Long, String> map = new HashMap<>(orders.size() * 2);
        for (ProductMapper.ActiveOrderRow row : orders) {
            map.putIfAbsent(row.getProductId(), row.getOrderNo());
        }
        return map;
    }

    private ProductVO.ListItem toListItem(ProductSummaryRow row, Set<Long> favorites) {
        ProductEnums.Cond cond = ProductEnums.Cond.of(row.getCondLevel());
        return new ProductVO.ListItem(
                String.valueOf(row.getId()),
                row.getTitle(),
                row.getPrice(),
                displayOrigPrice(row.getOrigPrice(), row.getPrice()),
                row.getCoverUrl(),
                cond.name(),
                cond.label(),
                row.getSchoolId(),
                favorites.contains(row.getId()),
                row.getRankTime(),
                row.getCreateTime());
    }

    /** 购入价只在高于售价时展示，否则原样返回会让「购入价 50 / 售价 60」看着像打折 */
    private static BigDecimal displayOrigPrice(BigDecimal orig, BigDecimal price) {
        if (orig == null || price == null || orig.compareTo(price) <= 0) {
            return null;
        }
        return orig;
    }

    /** 「我的发布」的 action 集合，前端只按字符串渲染按钮，不判断状态机 */
    private static List<String> actionsOf(ProductEnums.Status status) {
        return switch (status) {
            case ON_SALE -> List.of("EDIT", "OFF_SHELF", "SHARE");
            case OFF_SHELF -> List.of("EDIT", "ON_SHELF", "DELETE");
            case TRADING -> List.of("VIEW_ORDER");
            case SOLD -> List.of("VIEW_ORDER");
            case VIOLATED -> List.of();
            case DELETED -> List.of();
        };
    }

    private Map<String, Integer> countsOf(Long sellerId) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        // 四个键恒定存在：前端 tab 角标直接读，不用判空
        for (ProductEnums.Status s : List.of(ProductEnums.Status.ON_SALE, ProductEnums.Status.OFF_SHELF,
                ProductEnums.Status.TRADING, ProductEnums.Status.SOLD)) {
            counts.put(s.name(), 0);
        }
        for (ProductMapper.ProductStatusCount row : productMapper.countMineByStatus(sellerId)) {
            ProductEnums.Status s = ProductEnums.Status.of(row.getStatus());
            if (counts.containsKey(s.name())) {
                counts.put(s.name(), intOf(row.getTotal() == null ? 0L : row.getTotal()));
            }
        }
        return counts;
    }

    private Integer parseMineStatus(String statusParam) {
        if (statusParam == null || statusParam.isBlank()) {
            return null;
        }
        try {
            ProductEnums.Status status = ProductEnums.Status.valueOf(statusParam.trim().toUpperCase());
            if (status == ProductEnums.Status.DELETED) {
                // 已删除在「我的发布」里永远不可见，按 DELETED 查只会返回空列表让前端困惑
                throw BizException.paramInvalid("该状态不支持查询");
            }
            return status.code();
        } catch (IllegalArgumentException e) {
            throw BizException.paramInvalid("状态取值不合法");
        }
    }

    private void recordView(Long productId, Long uid) {
        if (uid == null) {
            return;
        }
        try {
            Boolean first = redis.opsForValue()
                    .setIfAbsent("mk:pv:" + productId + ":" + uid, "1", VIEW_DEDUP_TTL);
            if (Boolean.TRUE.equals(first)) {
                bizExecutor.execute(() -> {
                    try {
                        productMapper.incrementView(productId);
                    } catch (RuntimeException e) {
                        log.warn("浏览数累加失败 pid={}", productId, e);
                    }
                });
            }
        } catch (RuntimeException e) {
            // Redis 不可用就放弃这次的 UV 统计：浏览数不重要，不能让它影响详情页打开
            log.warn("浏览数去重失败，跳过计数 pid={}", productId, e);
        }
    }

    // ============================================================ 内部：分页

    private int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private Query buildQuery(ProductEnums.Sort sort, String priceMin, String priceMax,
                             String condLevels, String cursor, int size) {
        BigDecimal min = parseMoney(priceMin, "最低价");
        BigDecimal max = parseMoney(priceMax, "最高价");
        if (min != null && max != null && min.compareTo(max) > 0) {
            throw BizException.paramInvalid("价格区间填写有误");
        }

        Map<String, String> payload = cursorCodec.decode(cursor);
        LocalDateTime cursorTime = null;
        BigDecimal cursorPrice = null;
        Long cursorId = null;
        if (!payload.isEmpty()) {
            cursorId = parseCursorLong(payload.get("i"));
            if (sort == ProductEnums.Sort.NEW) {
                cursorTime = parseCursorTime(payload.get("t"));
            } else {
                cursorPrice = parseCursorPrice(payload.get("t"));
            }
        }
        return new Query(min, max, parseCondLevels(condLevels), cursorTime, cursorPrice, cursorId);
    }

    private String encodeFeedCursor(ProductSummaryRow last, ProductEnums.Sort sort) {
        Map<String, String> payload = new LinkedHashMap<>();
        if (sort == ProductEnums.Sort.NEW) {
            payload.put("t", last.getRankTime() == null ? "" : last.getRankTime().format(CURSOR_TIME));
        } else {
            payload.put("t", last.getPrice() == null ? "0" : last.getPrice().toPlainString());
        }
        payload.put("i", String.valueOf(last.getId()));
        return cursorCodec.encode(payload);
    }

    private String encodeMineCursor(ProductSummaryRow last) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("t", last.getCreateTime() == null ? "" : last.getCreateTime().format(CURSOR_TIME));
        payload.put("i", String.valueOf(last.getId()));
        return cursorCodec.encode(payload);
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

    private BigDecimal parseCursorPrice(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.paramInvalid("分页游标已失效，请刷新列表");
        }
        try {
            return new BigDecimal(raw);
        } catch (NumberFormatException e) {
            throw BizException.paramInvalid("分页游标已失效，请刷新列表");
        }
    }

    private List<Integer> parseCondLevels(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        List<Integer> codes = new ArrayList<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            ProductEnums.Cond cond = ProductEnums.Cond.parse(trimmed);
            if (cond != null && !codes.contains(cond.code())) {
                codes.add(cond.code());
            }
        }
        return codes.isEmpty() ? null : codes;
    }

    private BigDecimal parseMoney(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(raw.trim());
            if (value.scale() > 2) {
                throw BizException.paramInvalid(field + "最多两位小数");
            }
            return value.setScale(2, RoundingMode.UNNECESSARY);
        } catch (NumberFormatException | ArithmeticException e) {
            throw BizException.paramInvalid(field + "格式有误");
        }
    }

    /**
     * 搜索词归一化：去首尾空白、限长、过滤纯符号。
     *
     * <p>纯符号（{@code "..."}、{@code "***"}）当关键词会让 SQL 走全表扫描且必然无结果，
     * 与其返回空列表让前端展示「发布求购」，不如直接提示重新输入。
     */
    private String normalizeKeyword(String kw) {
        String trimmed = kw == null ? "" : kw.trim();
        if (trimmed.isEmpty()) {
            throw BizException.paramInvalid("请输入搜索关键词");
        }
        if (charCount(trimmed) > 50) {
            throw BizException.paramInvalid("搜索词最多 50 个字");
        }
        if (trimmed.replaceAll("[\\p{P}\\p{S}\\s]", "").isEmpty()) {
            throw BizException.paramInvalid("请输入有效的搜索词");
        }
        return trimmed;
    }

    /** LIKE 通配符转义：不转义的话用户搜 {@code %} 就是全表返回，搜 {@code _} 会命中一切单词 */
    private static String likePattern(String keyword) {
        String escaped = keyword
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String blankToNull(String raw) {
        return raw == null || raw.isBlank() ? null : raw;
    }

    private static int intOf(Integer value) {
        return value == null ? 0 : value;
    }

    private static int intOf(Long value) {
        if (value == null) {
            return 0;
        }
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : value.intValue();
    }

    /** 按码点计字，避免一个 emoji 被算成 2 个字导致「标题超长」 */
    private static int charCount(String text) {
        return text.codePointCount(0, text.length());
    }

    // ============================================================ 内部：数据结构

    /** 校验后的归一化结果，避免把 {@code ProductRequest} 的原始字符串一路传下去 */
    private record Validated(String title, String description, Integer categoryId,
                             ProductEnums.Cond cond, BigDecimal price, BigDecimal origPrice,
                             ProductEnums.Delivery delivery, String meetPlace, List<String> imageUrls,
                             String phone, String wechat, String qq) {
    }

    private record Query(BigDecimal priceMin, BigDecimal priceMax, List<Integer> condLevels,
                         LocalDateTime cursorTime, BigDecimal cursorPrice, Long cursorId) {

        boolean isFirstPage() {
            return cursorId == null;
        }
    }

    // ============================================================ 请求体

    /**
     * 发布 / 编辑的请求体（API-P09 / P10 共用）。
     *
     * <p>注解只做「有没有传、长度上限」这类基础校验，业务规则（价格下限、分类是否启用）
     * 一律在 Service 里做——注解来自 Bean Validation，拿不到 {@code ConfigService}。
     * 两处都校验而不是只留一处：注解失败能给出字段级 {@code data.errors}，体验更好。
     */
    public record ProductRequest(
            @NotBlank(message = "请填写标题") @Size(max = MAX_TITLE, message = "标题过长") String title,
            @NotBlank(message = "请填写描述") @Size(max = MAX_DESCRIPTION, message = "描述过长") String description,
            @NotNull(message = "请选择分类") Integer categoryId,
            @NotBlank(message = "请选择成色") String condLevel,
            @NotBlank(message = "请填写售价") String price,
            String origPrice,
            List<String> images,
            @NotBlank(message = "请选择交付方式") String deliveryType,
            String meetPlace,
            @Valid @NotNull(message = "请至少填写一种联系方式") ContactRequest contact,
            Boolean aiGenerated) {
    }

    /** 联系方式。三项都为空会被拒；手机号填了就必须是 11 位 */
    public record ContactRequest(
            @Size(max = 20, message = "手机号过长") String phone,
            @Size(max = 64, message = "微信号过长") String wechat,
            @Size(max = 24, message = "QQ 号过长") String qq) {
    }
}
