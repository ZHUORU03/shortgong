package com.campusmarket.app.module.wanted;

import com.campusmarket.app.module.market.product.ProductEnums;
import com.campusmarket.app.module.system.category.CategoryMapper;
import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.module.trade.order.ContactViewLogMapper;
import com.campusmarket.app.support.content.ContentGuard;
import com.campusmarket.app.support.crypto.ContactCipher;
import com.campusmarket.app.support.ratelimit.RateLimiter;
import com.campusmarket.app.web.cursor.CursorCodec;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.campusmarket.common.money.MoneyUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 求购：发布、广场、详情、联系、解决、关闭、重发、我的、角标。
 *
 * <h3>求购是「第二类供给」</h3>
 * 与商品（卖家卖）对称：求购是「买家想买」。它没有订单、没有资金流转，
 * 只有「发布 → 有效 15 天 → 解决/关闭/过期」的生命周期。所以这里没有金额冻结、
 * 没有回调、没有定时转账——只有一条「联系方式查看」的频控（10 次/日）需要认真做，
 * 因为它是求购唯一的隐私边界。
 */
@Service
public class WantedService {

    private static final Logger log = LoggerFactory.getLogger(WantedService.class);

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 30;
    private static final DateTimeFormatter CURSOR_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final String SCENE_WANTED_CONTACT = "wanted-contact";

    private final WantedMapper wantedMapper;
    private final CategoryMapper categoryMapper;
    private final com.campusmarket.app.module.system.user.UserMapper userMapper;
    private final ConfigService configService;
    private final ContactCipher contactCipher;
    private final ContentGuard contentGuard;
    private final RateLimiter rateLimiter;
    private final ContactViewLogMapper contactViewLogMapper;
    private final CursorCodec cursorCodec;

    public WantedService(WantedMapper wantedMapper,
                         CategoryMapper categoryMapper,
                         com.campusmarket.app.module.system.user.UserMapper userMapper,
                         ConfigService configService,
                         ContactCipher contactCipher,
                         ContentGuard contentGuard,
                         RateLimiter rateLimiter,
                         ContactViewLogMapper contactViewLogMapper,
                         CursorCodec cursorCodec) {
        this.wantedMapper = wantedMapper;
        this.categoryMapper = categoryMapper;
        this.userMapper = userMapper;
        this.configService = configService;
        this.contactCipher = contactCipher;
        this.contentGuard = contentGuard;
        this.rateLimiter = rateLimiter;
        this.contactViewLogMapper = contactViewLogMapper;
        this.cursorCodec = cursorCodec;
    }

    // ---------------------------------------------------------------- W03 发布

    /**
     * 发布求购。机审 + 预算校验 + 联系方式校验 + 单用户有效上限。
     *
     * <p>有效期 15 天（{@code mk.wanted.expire.days}）；单用户同时有效上限 5 条
     * （{@code mk.wanted.max.active}）。超过上限直接拒绝，避免刷屏。
     */
    public WantedVO.PublishResult publish(Long uid, Integer tokenSchoolId, WantedRequest.Publish request) {
        int schoolId = requireSchoolId(tokenSchoolId);
        requirePhone(uid);
        String title = request.title().trim();
        contentGuard.assertClean(title, request.description());

        int categoryId = parseCategoryId(request.categoryId());
        if (categoryMapper.countActiveById(categoryId) == 0) {
            throw new BizException(ErrorCode.CATEGORY_NOT_FOUND);
        }

        BigDecimal budgetMin = parseBudget(request.budgetMin(), false);
        BigDecimal budgetMax = parseBudget(request.budgetMax(), true);
        if (budgetMin != null && budgetMax.compareTo(budgetMin) < 0) {
            throw new BizException(ErrorCode.WANTED_BUDGET_INVALID);
        }

        ProductEnums.Cond cond = ProductEnums.Cond.parse(request.condLevel());
        ProductEnums.Delivery delivery = ProductEnums.Delivery.parse(request.deliveryType());
        if (delivery == null) {
            throw BizException.paramInvalid("请选择交付方式");
        }

        String phone = normalizePhone(request.phone());
        String wechat = nullToEmpty(request.wechat()).trim();
        String qq = nullToEmpty(request.qq()).trim();
        if (phone == null && wechat.isEmpty() && qq.isEmpty()) {
            throw BizException.paramInvalid("请至少留下一种联系方式");
        }

        int maxActive = Math.max(1, configService.getInt("mk.wanted.max.active", 5));
        if (wantedMapper.countActive(uid) >= maxActive) {
            throw new BizException(ErrorCode.RATE_LIMITED, "同时有效的求购已达 " + maxActive + " 条上限");
        }

        int expireDays = Math.max(1, configService.getInt("mk.wanted.expire.days", 15));
        LocalDateTime expireAt = LocalDateTime.now().plusDays(expireDays);

        Wanted wanted = new Wanted();
        wanted.setSchoolId(schoolId);
        wanted.setUserId(uid);
        wanted.setCategoryId(categoryId);
        wanted.setTitle(title);
        wanted.setBudgetMin(budgetMin);
        wanted.setBudgetMax(budgetMax);
        wanted.setCondLevel(cond == null ? null : cond.code());
        wanted.setDeliveryType(delivery.code());
        wanted.setDescription(nullToEmpty(request.description()).trim());
        wanted.setContactPhoneCipher(contactCipher.encrypt(phone));
        wanted.setContactPhoneTail(ContactCipher.tailOf(phone));
        wanted.setContactWechat(wechat);
        wanted.setContactQq(qq);
        wanted.setStatus(WantedEnums.Status.ACTIVE.code());
        wanted.setExpireTime(expireAt);

        wantedMapper.insert(wanted);
        log.info("发布求购 id={} uid={} category={} budget=[{},{}]",
                wanted.getId(), uid, categoryId, budgetMin, budgetMax);
        return new WantedVO.PublishResult(String.valueOf(wanted.getId()), expireAt,
                WantedEnums.Status.ACTIVE.apiName());
    }

    // ---------------------------------------------------------------- W01 广场

    /**
     * 求购广场（免鉴权）。只返回本校有效且未过期的求购。
     *
     * <p>免鉴权但需要 {@code schoolId}：未选校返回 1007（与商品列表一致，学校是数据边界）。
     */
    public WantedVO.Page feed(Integer tokenSchoolId, Integer categoryId, String cursor, Integer limit,
                              Long currentUid) {
        int schoolId = requireSchoolId(tokenSchoolId);
        int size = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);

        LocalDateTime cursorTime = null;
        Long cursorId = null;
        if (cursor != null && !cursor.isBlank()) {
            Map<String, String> payload = cursorCodec.decode(cursor);
            cursorTime = parseCursorTime(payload.get("t"));
            cursorId = parseCursorId(payload.get("i"));
        }

        List<WantedCardRow> rows = wantedMapper.selectFeed(schoolId, categoryId, cursorTime, cursorId, size + 1);
        boolean hasMore = rows.size() > size;
        List<WantedCardRow> page = hasMore ? rows.subList(0, size) : rows;

        List<WantedVO.Card> items = new ArrayList<>(page.size());
        for (WantedCardRow row : page) {
            boolean mine = currentUid != null && row.getUserId() != null && row.getUserId().equals(currentUid);
            items.add(new WantedVO.Card(
                    String.valueOf(row.getId()), row.getTitle(), row.getBudgetMin(), row.getBudgetMax(),
                    nullToEmpty(row.getCategoryName()),
                    ProductEnums.Cond.of(row.getCondLevel()).label(),
                    row.getCreateTime(), remainDays(row.getExpireTime()), mine,
                    nullToEmpty(row.getDescription())));
        }
        String nextCursor = hasMore && !page.isEmpty() ? encodeCursor(page.get(page.size() - 1)) : null;
        return new WantedVO.Page(items, nextCursor, hasMore);
    }

    // ---------------------------------------------------------------- W02 详情

    /**
     * 求购详情（免鉴权）。不含完整联系方式（走 W04）。
     *
     * <p>{@code canContact} 由「是否本人」+「今日剩余次数」共同决定：
     * 本人不给自己计数也不展示联系按钮；他人看今日额度。
     */
    public WantedVO.Detail detail(Long id, Long currentUid) {
        WantedDetailRow row = wantedMapper.selectDetail(id);
        if (row == null) {
            throw new BizException(ErrorCode.WANTED_NOT_FOUND);
        }
        WantedEnums.Status status = WantedEnums.Status.of(row.getStatus());
        boolean mine = currentUid != null && row.getUserId().equals(currentUid);
        boolean expired = status == WantedEnums.Status.ACTIVE && row.getExpireTime() != null
                && row.getExpireTime().isBefore(LocalDateTime.now());

        // 联系方式是否可见：本人恒可（不计数），他人看今日额度
        boolean canContact = mine || (!expired && status == WantedEnums.Status.ACTIVE
                && currentUid != null
                && rateLimiter.remaining(currentUid, SCENE_WANTED_CONTACT, contactDailyLimit()) > 0);
        String contactTip = null;
        if (!mine && !expired && status == WantedEnums.Status.ACTIVE && currentUid != null
                && rateLimiter.remaining(currentUid, SCENE_WANTED_CONTACT, contactDailyLimit()) <= 0) {
            contactTip = "今日查看次数已用完";
        }

        // 旁路自增浏览数（失败不影响详情返回）
        try {
            wantedMapper.incrementView(id);
        } catch (RuntimeException e) {
            log.warn("求购浏览数自增失败（忽略） id={}", id, e);
        }

        return new WantedVO.Detail(
                String.valueOf(row.getId()), row.getTitle(), nullToEmpty(row.getDescription()),
                row.getBudgetMin(), row.getBudgetMax(),
                row.getCategoryId(), nullToEmpty(row.getCategoryName()),
                row.getCondLevel(), ProductEnums.Cond.of(row.getCondLevel()).label(),
                ProductEnums.Delivery.of(row.getDeliveryType()).name(),
                status.apiName(), status.label(),
                row.getExpireTime(), remainDays(row.getExpireTime()),
                row.getViewCount() == null ? 0 : row.getViewCount(),
                row.getContactCount() == null ? 0 : row.getContactCount(),
                mine,
                new WantedVO.Publisher(String.valueOf(row.getUserId()),
                        nullToEmpty(row.getPublisherNickname()), nullToEmpty(row.getPublisherAvatar())),
                canContact, contactTip,
                WantedEnums.actionsOf(status, mine).stream().map(Enum::name).toList());
    }

    // ---------------------------------------------------------------- W04 联系

    /**
     * 查看求购人联系方式。频控：单用户 10 次/日；每次成功 {@code contact_count+1} 并留痕。
     *
     * <p>不返回给自己（{@code 4004}）；已失效的求购不给联系方式（{@code 4002}）。
     */
    public WantedVO.Contact contact(Long id, Long uid) {
        Wanted wanted = wantedMapper.selectById(id);
        if (wanted == null) {
            throw new BizException(ErrorCode.WANTED_NOT_FOUND);
        }
        if (wanted.getUserId().equals(uid)) {
            throw new BizException(ErrorCode.WANTED_STATUS_ILLEGAL, "不能查看自己的求购联系方式");
        }
        WantedEnums.Status status = WantedEnums.Status.of(wanted.getStatus());
        if (status != WantedEnums.Status.ACTIVE || wanted.getExpireTime() != null
                && wanted.getExpireTime().isBefore(LocalDateTime.now())) {
            throw new BizException(ErrorCode.WANTED_EXPIRED);
        }

        int limit = contactDailyLimit();
        if (!rateLimiter.tryAcquire(uid, SCENE_WANTED_CONTACT, limit)) {
            throw new BizException(ErrorCode.WANTED_CONTACT_LIMIT);
        }

        String phone = wanted.getContactPhoneCipher() == null
                ? null : contactCipher.decrypt(wanted.getContactPhoneCipher());
        try {
            wantedMapper.incrementContact(id);
            contactViewLogMapper.insert("WANTED", id, uid, wanted.getUserId());
        } catch (RuntimeException e) {
            // 计数/留痕失败不拦用户拿联系方式，但必须记日志（留痕是争议证据）
            log.error("求购联系方式计数/留痕失败 id={} viewer={}", id, uid, e);
        }
        log.info("查看求购联系方式 id={} viewer={} viewed={}", id, uid, wanted.getUserId());
        return new WantedVO.Contact(phone, nullToEmpty(wanted.getContactWechat()),
                nullToEmpty(wanted.getContactQq()), rateLimiter.remaining(uid, SCENE_WANTED_CONTACT, limit));
    }

    // ---------------------------------------------------------------- W05/W06/W07

    /** 标记已解决（仅发布人） */
    public WantedVO.OpResult resolve(Long id, Long uid) {
        Wanted wanted = requireMine(id, uid);
        if (WantedEnums.Status.of(wanted.getStatus()) != WantedEnums.Status.ACTIVE) {
            throw new BizException(ErrorCode.WANTED_STATUS_ILLEGAL);
        }
        LocalDateTime now = LocalDateTime.now();
        if (wantedMapper.casResolve(id, uid, now) == 0) {
            throw new BizException(ErrorCode.WANTED_STATUS_ILLEGAL);
        }
        log.info("求购标记已解决 id={} uid={}", id, uid);
        return new WantedVO.OpResult(WantedEnums.Status.RESOLVED.apiName(),
                WantedEnums.Status.RESOLVED.label(), now);
    }

    /** 关闭（仅发布人） */
    public WantedVO.OpResult close(Long id, Long uid, String reason) {
        Wanted wanted = requireMine(id, uid);
        if (WantedEnums.Status.of(wanted.getStatus()) != WantedEnums.Status.ACTIVE) {
            throw new BizException(ErrorCode.WANTED_STATUS_ILLEGAL);
        }
        String r = nullToEmpty(reason).trim();
        if (r.length() > 100) {
            throw BizException.paramInvalid("关闭原因不能超过 100 字");
        }
        if (wantedMapper.casClose(id, uid, r) == 0) {
            throw new BizException(ErrorCode.WANTED_STATUS_ILLEGAL);
        }
        log.info("求购关闭 id={} uid={} reason={}", id, uid, r);
        return new WantedVO.OpResult(WantedEnums.Status.CLOSED.apiName(),
                WantedEnums.Status.CLOSED.label(), LocalDateTime.now());
    }

    /**
     * 重新发布（仅发布人，且仅已解决/已过期/已关闭）。
     *
     * <p>复制原内容生成**新**求购（新 id、新 15 天有效期），原单状态不变。
     */
    public WantedVO.RepublishResult republish(Long id, Long uid) {
        Wanted original = requireMine(id, uid);
        WantedEnums.Status status = WantedEnums.Status.of(original.getStatus());
        if (status == WantedEnums.Status.ACTIVE) {
            throw new BizException(ErrorCode.WANTED_STATUS_ILLEGAL, "有效的求购无需重新发布");
        }
        if (status == WantedEnums.Status.VIOLATED) {
            throw new BizException(ErrorCode.WANTED_STATUS_ILLEGAL, "违规求购不能重新发布");
        }

        int expireDays = Math.max(1, configService.getInt("mk.wanted.expire.days", 15));
        LocalDateTime expireAt = LocalDateTime.now().plusDays(expireDays);

        Wanted copy = new Wanted();
        copy.setSchoolId(original.getSchoolId());
        copy.setUserId(uid);
        copy.setCategoryId(original.getCategoryId());
        copy.setTitle(original.getTitle());
        copy.setBudgetMin(original.getBudgetMin());
        copy.setBudgetMax(original.getBudgetMax());
        copy.setCondLevel(original.getCondLevel());
        copy.setDeliveryType(original.getDeliveryType());
        copy.setDescription(original.getDescription());
        copy.setContactPhoneCipher(original.getContactPhoneCipher());
        copy.setContactPhoneTail(original.getContactPhoneTail());
        copy.setContactWechat(original.getContactWechat());
        copy.setContactQq(original.getContactQq());
        copy.setStatus(WantedEnums.Status.ACTIVE.code());
        copy.setExpireTime(expireAt);
        wantedMapper.insert(copy);
        log.info("求购重新发布 old={} new={} uid={}", id, copy.getId(), uid);
        return new WantedVO.RepublishResult(String.valueOf(copy.getId()), expireAt);
    }

    // ---------------------------------------------------------------- W08 我的

    public WantedVO.Page mine(Long uid, String statusParam, String cursor, Integer limit) {
        Integer status = statusParam == null ? null : WantedEnums.parseStatus(statusParam).code();
        int size = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);

        LocalDateTime cursorTime = null;
        Long cursorId = null;
        if (cursor != null && !cursor.isBlank()) {
            Map<String, String> payload = cursorCodec.decode(cursor);
            cursorTime = parseCursorTime(payload.get("t"));
            cursorId = parseCursorId(payload.get("i"));
        }

        List<WantedCardRow> rows = wantedMapper.selectMine(uid, status, cursorTime, cursorId, size + 1);
        boolean hasMore = rows.size() > size;
        List<WantedCardRow> page = hasMore ? rows.subList(0, size) : rows;

        List<WantedVO.Card> items = new ArrayList<>(page.size());
        for (WantedCardRow row : page) {
            items.add(new WantedVO.Card(
                    String.valueOf(row.getId()), row.getTitle(), row.getBudgetMin(), row.getBudgetMax(),
                    nullToEmpty(row.getCategoryName()),
                    ProductEnums.Cond.of(row.getCondLevel()).label(),
                    row.getCreateTime(), remainDays(row.getExpireTime()), true,
                    nullToEmpty(row.getDescription())));
        }
        String nextCursor = hasMore && !page.isEmpty() ? encodeCursor(page.get(page.size() - 1)) : null;
        return new WantedVO.Page(items, nextCursor, hasMore);
    }

    // ---------------------------------------------------------------- W09 角标

    /**
     * 本校近 7 天新增有效求购数（免鉴权）。缓存 5 分钟。
     */
    public WantedVO.NewCount newCount(Integer tokenSchoolId) {
        int schoolId = requireSchoolId(tokenSchoolId);
        LocalDateTime since = LocalDateTime.now().minusDays(7);
        int count = wantedMapper.countWeekNew(schoolId, since);
        return new WantedVO.NewCount(count);
    }

    // ---------------------------------------------------------------- 内部

    private Wanted requireMine(Long id, Long uid) {
        Wanted wanted = wantedMapper.selectById(id);
        if (wanted == null) {
            throw new BizException(ErrorCode.WANTED_NOT_FOUND);
        }
        if (!wanted.getUserId().equals(uid)) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅发布人可操作");
        }
        return wanted;
    }

    private int contactDailyLimit() {
        return Math.max(1, configService.getInt("mk.wanted.contact.daily.limit", 10));
    }

    private int requireSchoolId(Integer tokenSchoolId) {
        if (tokenSchoolId == null || tokenSchoolId <= 0) {
            throw new BizException(ErrorCode.SCHOOL_NOT_SELECTED);
        }
        return tokenSchoolId;
    }

    /** v1.3 真用户门槛：发布求购必须已绑手机号（1108），与发布商品/下单口径一致 */
    private void requirePhone(Long uid) {
        String phoneHash = userMapper.selectPhoneHash(uid);
        if (phoneHash == null || phoneHash.isBlank()) {
            throw new BizException(ErrorCode.PHONE_REQUIRED);
        }
    }

    private static int parseCategoryId(String raw) {
        try {
            int id = Integer.parseInt(raw == null ? "" : raw.trim());
            if (id <= 0) {
                throw BizException.paramInvalid("分类 ID 不合法");
            }
            return id;
        } catch (NumberFormatException e) {
            throw BizException.paramInvalid("分类 ID 不合法");
        }
    }

    private static BigDecimal parseBudget(String raw, boolean required) {
        if (raw == null || raw.isBlank()) {
            if (required) {
                throw BizException.paramInvalid("请填写预算上限");
            }
            return null;
        }
        try {
            BigDecimal value = MoneyUtil.of(raw);
            if (value.compareTo(new BigDecimal("0.10")) < 0) {
                throw new BizException(ErrorCode.WANTED_BUDGET_INVALID, "预算不能低于 ¥0.10");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.WANTED_BUDGET_INVALID);
        }
    }

    private static String normalizePhone(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String phone = raw.trim();
        if (!PHONE.matcher(phone).matches()) {
            throw BizException.paramInvalid("手机号格式不正确");
        }
        return phone;
    }

    private static int remainDays(LocalDateTime expireTime) {
        if (expireTime == null) {
            return 0;
        }
        long days = Duration.between(LocalDateTime.now(), expireTime).toDays();
        return (int) Math.max(0, days);
    }

    private String encodeCursor(WantedCardRow last) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("t", last.getCreateTime() == null ? "" : last.getCreateTime().format(CURSOR_TIME));
        payload.put("i", last.getCursorId() == null ? "0" : String.valueOf(last.getCursorId()));
        return cursorCodec.encode(payload);
    }

    private static LocalDateTime parseCursorTime(String value) {
        if (value == null || value.isBlank()) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
        try {
            return LocalDateTime.parse(value, CURSOR_TIME);
        } catch (RuntimeException e) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
    }

    private static Long parseCursorId(String value) {
        try {
            return value == null ? 0L : Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw BizException.paramInvalid("游标已失效，请刷新");
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
