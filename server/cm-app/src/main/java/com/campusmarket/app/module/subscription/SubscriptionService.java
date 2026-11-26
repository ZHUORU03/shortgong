package com.campusmarket.app.module.subscription;

import com.campusmarket.app.module.system.category.CategoryMapper;
import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.module.system.user.User;
import com.campusmarket.app.module.system.user.UserMapper;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 订阅与提醒：订阅增删查、提醒设置、额度上报（M05~M09）。
 *
 * <p>订阅是「本校上新/降价」的匹配条件，不产生订单、不产生资金。
 * 唯一要守的纪律是「幂等」：重复订阅返回既有行（不报错），靠唯一索引 + 1062，
 * 而不是先查后插（先查后插有竞态，项目已踩过）。
 */
@Service
public class SubscriptionService {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionService.class);

    private final SubscriptionMapper subscriptionMapper;
    private final WxQuotaMapper wxQuotaMapper;
    private final UserMapper userMapper;
    private final CategoryMapper categoryMapper;
    private final ConfigService configService;

    public SubscriptionService(SubscriptionMapper subscriptionMapper,
                               WxQuotaMapper wxQuotaMapper,
                               UserMapper userMapper,
                               CategoryMapper categoryMapper,
                               ConfigService configService) {
        this.subscriptionMapper = subscriptionMapper;
        this.wxQuotaMapper = wxQuotaMapper;
        this.userMapper = userMapper;
        this.categoryMapper = categoryMapper;
        this.configService = configService;
    }

    // ---------------------------------------------------------------- M05 订阅列表

    /**
     * 订阅列表：设置 + 关键词 + 分类 + 上限。
     */
    public SubscriptionVO.ListView list(Long uid) {
        List<SubscriptionRow> rows = subscriptionMapper.selectList(uid);
        List<SubscriptionVO.Keyword> keywords = new ArrayList<>();
        List<SubscriptionVO.CategorySub> categories = new ArrayList<>();
        for (SubscriptionRow row : rows) {
            SubscriptionEnums.Type t = SubscriptionEnums.Type.of(row.getType());
            if (t == SubscriptionEnums.Type.KEYWORD) {
                keywords.add(new SubscriptionVO.Keyword(
                        String.valueOf(row.getId()), nullToEmpty(row.getKeyword()),
                        row.getSchoolId() == null ? 0 : row.getSchoolId()));
            } else if (t == SubscriptionEnums.Type.CATEGORY) {
                categories.add(new SubscriptionVO.CategorySub(
                        String.valueOf(row.getId()),
                        row.getTargetId() == null ? null : String.valueOf(row.getTargetId()),
                        nullToEmpty(row.getCategoryName())));
            }
        }
        return new SubscriptionVO.ListView(
                settings(uid),
                keywords,
                categories,
                new SubscriptionVO.Limits(keywordMax(), categoryMax()));
    }

    // ---------------------------------------------------------------- M06 新增订阅

    /**
     * 新增订阅（关键词 / 分类）。重复订阅返回既有行，不报 5003。
     *
     * <p>关键词 2-20 字；分类必须是启用的分类。上限各 10（{@code mk.subscribe.max.*}）。
     */
    public SubscriptionVO.AddResult add(Long uid, Integer tokenSchoolId, SubscriptionRequest.Add request) {
        int schoolId = requireSchoolId(tokenSchoolId);
        SubscriptionEnums.Type type = SubscriptionEnums.parseType(request.type());

        if (type == SubscriptionEnums.Type.KEYWORD) {
            return addKeyword(uid, schoolId, request.keyword());
        }
        return addCategory(uid, schoolId, request.targetId());
    }

    private SubscriptionVO.AddResult addKeyword(Long uid, int schoolId, String rawKeyword) {
        String keyword = normalizeKeyword(rawKeyword);
        if (subscriptionMapper.countByType(uid, SubscriptionEnums.Type.KEYWORD.code()) >= keywordMax()) {
            throw new BizException(ErrorCode.SUBSCRIPTION_LIMIT);
        }

        Subscription sub = new Subscription();
        sub.setUserId(uid);
        sub.setType(SubscriptionEnums.Type.KEYWORD.code());
        sub.setKeyword(keyword);
        sub.setSchoolId(schoolId);
        try {
            subscriptionMapper.insert(sub);
        } catch (DuplicateKeyException e) {
            Subscription existing = subscriptionMapper.selectByKeyword(
                    uid, SubscriptionEnums.Type.KEYWORD.code(), keyword);
            if (existing != null) {
                return new SubscriptionVO.AddResult(String.valueOf(existing.getId()),
                        SubscriptionEnums.Type.KEYWORD.apiName(), keyword, null);
            }
            throw e;
        }
        return new SubscriptionVO.AddResult(String.valueOf(sub.getId()),
                SubscriptionEnums.Type.KEYWORD.apiName(), keyword, null);
    }

    private SubscriptionVO.AddResult addCategory(Long uid, int schoolId, Integer targetId) {
        if (targetId == null || targetId <= 0) {
            throw BizException.paramInvalid("分类订阅必须提供分类 ID");
        }
        if (categoryMapper.countActiveById(targetId) == 0) {
            throw BizException.paramInvalid("分类不存在或已停用");
        }
        if (subscriptionMapper.countByType(uid, SubscriptionEnums.Type.CATEGORY.code()) >= categoryMax()) {
            throw new BizException(ErrorCode.SUBSCRIPTION_LIMIT);
        }

        Subscription sub = new Subscription();
        sub.setUserId(uid);
        sub.setType(SubscriptionEnums.Type.CATEGORY.code());
        sub.setTargetId(targetId.longValue());
        sub.setSchoolId(schoolId);
        try {
            subscriptionMapper.insert(sub);
        } catch (DuplicateKeyException e) {
            Subscription existing = subscriptionMapper.selectByTarget(
                    uid, SubscriptionEnums.Type.CATEGORY.code(), targetId.longValue());
            if (existing != null) {
                return new SubscriptionVO.AddResult(String.valueOf(existing.getId()),
                        SubscriptionEnums.Type.CATEGORY.apiName(), null, String.valueOf(targetId));
            }
            throw e;
        }
        return new SubscriptionVO.AddResult(String.valueOf(sub.getId()),
                SubscriptionEnums.Type.CATEGORY.apiName(), null, String.valueOf(targetId));
    }

    // ---------------------------------------------------------------- M07 删除订阅

    /**
     * 删除订阅（仅本人）。不存在或非本人返回 5003（幂等，不泄露存在性）。
     */
    public SubscriptionVO.DeleteResult delete(Long uid, Long id) {
        if (subscriptionMapper.deleteById(id, uid) == 0) {
            throw new BizException(ErrorCode.SUBSCRIPTION_DUPLICATE, "订阅不存在或已删除");
        }
        return new SubscriptionVO.DeleteResult(true);
    }

    // ---------------------------------------------------------------- M08 提醒设置

    /**
     * 提醒设置（读）。enabled + 免打扰时段 + 日上限。
     */
    public SubscriptionVO.Settings settings(Long uid) {
        User user = userMapper.selectById(uid);
        boolean enabled = user == null || user.getAlertEnabled() == null || user.getAlertEnabled() == 1;
        return new SubscriptionVO.Settings(
                enabled,
                configService.getString("mk.alert.quiet.start", "22:00"),
                configService.getString("mk.alert.quiet.end", "08:00"),
                configService.getInt("mk.alert.daily.limit", 3));
    }

    /**
     * 提醒设置（写）。只改 {@code ct_user.alert_enabled}（落库不落 Redis，v1.1 D16）。
     */
    public SubscriptionVO.Settings updateSettings(Long uid, SubscriptionRequest.UpdateSettings request) {
        userMapper.updateAlertEnabled(uid, request.enabled() ? 1 : 0);
        return settings(uid);
    }

    // ---------------------------------------------------------------- M09 额度上报

    /**
     * 订阅额度上报。{@code remain_cnt + 1}，返回上报后的剩余额度。
     */
    public SubscriptionVO.QuotaResult reportQuota(Long uid, SubscriptionRequest.ReportQuota request) {
        String templateKey = SubscriptionEnums.normalizeTemplateKey(request.templateKey());
        wxQuotaMapper.reportQuota(uid, templateKey);
        Integer remain = wxQuotaMapper.selectRemain(uid, templateKey);
        return new SubscriptionVO.QuotaResult(templateKey, remain == null ? 0 : remain);
    }

    // ---------------------------------------------------------------- 内部

    private int requireSchoolId(Integer tokenSchoolId) {
        if (tokenSchoolId == null || tokenSchoolId <= 0) {
            throw new BizException(ErrorCode.SCHOOL_NOT_SELECTED);
        }
        return tokenSchoolId;
    }

    private int keywordMax() {
        return Math.max(1, configService.getInt("mk.subscribe.max.keyword", 10));
    }

    private int categoryMax() {
        return Math.max(1, configService.getInt("mk.subscribe.max.category", 10));
    }

    private static String normalizeKeyword(String raw) {
        if (raw == null || raw.isBlank()) {
            throw BizException.paramInvalid("关键词订阅必须提供关键词");
        }
        String keyword = raw.trim();
        if (keyword.length() < 2 || keyword.length() > 20) {
            throw BizException.paramInvalid("关键词需 2-20 字");
        }
        return keyword;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
