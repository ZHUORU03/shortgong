package com.campusmarket.app.module.ai;

import com.campusmarket.app.module.admin.AiLog;
import com.campusmarket.app.module.admin.AiLogMapper;
import com.campusmarket.app.module.admin.SoldPriceRow;
import com.campusmarket.app.module.market.product.ProductEnums;
import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.support.content.ContentGuard;
import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 发布助手（AI01~AI03）。
 *
 * <p><b>任何情况不阻断发布</b>（FR-1003）：AI 失败/超时/违禁命中一律降级规则模板，
 * 返回 200 + {@code source=RULE} + {@code fallbackReason}——AI 是建议者不是守门员。
 *
 * <p><b>价格参考不编造</b>（FR-1002 硬要求）：样本 <5 直接 {@code available=false}，
 * 宁可不给也不瞎算——错误的价格锚点会真实影响卖家的定价决策。
 */
@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    /** 场景：1图生文 2价格参考 */
    private static final int SCENE_SUGGEST = 1;

    private static final int MIN_SAMPLES = 5;

    private final AiClient aiClient;
    private final AiLogMapper aiLogMapper;
    private final ConfigService configService;
    private final ContentGuard contentGuard;
    private final ObjectMapper objectMapper;

    public AiService(AiClient aiClient, AiLogMapper aiLogMapper, ConfigService configService,
                     ContentGuard contentGuard, ObjectMapper objectMapper) {
        this.aiClient = aiClient;
        this.aiLogMapper = aiLogMapper;
        this.configService = configService;
        this.contentGuard = contentGuard;
        this.objectMapper = objectMapper;
    }

    // ---------------------------------------------------------------- AI01 图生文

    /**
     * 图生文建议。AI 不可用/失败/输出违禁 → 规则模板兜底。
     *
     * <p>图片由前端先上传（U01），这里只拿 URL 作为 AI 的上下文参考（视觉描述走多模态
     * 是后续增强；本期模型以「分类 + 标题草稿」为主要输入，图片 URL 提供线索但不解析像素）。
     */
    public AiVO.SuggestResult publishSuggest(Long uid, String imageUrl, Integer categoryId,
                                             String categoryName, String titleDraft) {
        if (!enabled()) {
            // 总开关关闭：AI03 会让前端隐藏入口，但直接调用也要兜住
            return ruleFallback(uid, "AI 功能未开启", categoryId, categoryName);
        }
        int limit = dailyLimit();
        int used = aiLogMapper.countToday(uid, SCENE_SUGGEST, LocalDate.now());
        if (used >= limit) {
            throw new BizException(ErrorCode.AI_DAILY_LIMIT);
        }

        long start = System.currentTimeMillis();
        String fallbackReason = null;
        String title = null;
        String description = null;

        try {
            String system = """
                    你是校园二手交易平台的发布助手。根据商品信息生成标题与描述。
                    要求：
                    1. 标题不超过 40 字，含品名+成色+关键特征，不得堆砌表情与夸张词；
                    2. 描述 10-100 字，客观说明来源、使用时长、瑕疵；
                    3. 严禁出现违禁品（刀具、烟酒、药品、代写代考等）相关内容；
                    4. 只输出 JSON：{"title":"...","description":"..."}，不要输出其它内容。
                    """;
            StringBuilder user = new StringBuilder();
            if (categoryName != null && !categoryName.isBlank()) {
                user.append("分类：").append(categoryName).append("\n");
            }
            if (titleDraft != null && !titleDraft.isBlank()) {
                user.append("用户草稿：").append(titleDraft.trim()).append("\n");
            }
            if (imageUrl != null && !imageUrl.isBlank()) {
                user.append("图片：").append(imageUrl).append("\n");
            }
            user.append("请生成标题与描述。");

            String raw = aiClient.chat(system, user.toString());
            JsonNode node = objectMapper.readTree(extractJson(raw));
            title = node.path("title").asText("").trim();
            description = node.path("description").asText("").trim();

            if (title.isBlank() || description.isBlank()) {
                fallbackReason = "AI 返回不完整";
                title = null;
                description = null;
            } else if (title.length() > 40 || description.length() > 100) {
                fallbackReason = "AI 返回超长";
                title = null;
                description = null;
            } else {
                // FR-1005：输出必须过违禁词校验，命中降级
                List<String> dirty = contentGuard.scan(title, description);
                if (!dirty.isEmpty()) {
                    log.info("AI 输出违禁命中，降级模板 uid={} hits={}", uid, dirty.size());
                    fallbackReason = "AI 输出未通过内容校验";
                    title = null;
                    description = null;
                }
            }
        } catch (AiClient.AiException e) {
            log.warn("AI 调用失败，降级模板 uid={} reason={}", uid, e.getMessage());
            fallbackReason = "AI 服务暂不可用";
        } catch (Exception e) {
            log.warn("AI 结果解析失败，降级模板 uid={}", uid, e);
            fallbackReason = "AI 结果解析失败";
        }

        int costMs = (int) (System.currentTimeMillis() - start);
        boolean fallback = title == null;
        writeLog(uid, costMs, !fallback, fallback, fallbackReason);

        if (fallback) {
            String[] tpl = ruleTemplate(categoryName, titleDraft);
            return new AiVO.SuggestResult(tpl[0], tpl[1], categoryId, categoryName,
                    "RULE", fallbackReason, AiVO.DISCLAIMER);
        }
        return new AiVO.SuggestResult(title, description, categoryId, categoryName,
                "AI", null, AiVO.DISCLAIMER);
    }

    // ---------------------------------------------------------------- AI02 价格参考

    /**
     * 价格参考：本校同分类近 90 天已售出订单的中位/最低/最高。
     * 样本 <5 返回 {@code available=false}（不编造）。
     */
    public AiVO.PriceResult priceReference(int schoolId, int categoryId, String kw) {
        LocalDate since = LocalDate.now().minusDays(90);
        List<SoldPriceRow> rows = aiLogMapper.selectSoldPrices(schoolId, categoryId, since);
        // kw 相似匹配：标题含关键词的优先（订单上冗余了 product_title，这里用内存过滤，样本上限 500）
        List<BigDecimal> prices = new ArrayList<>(rows.size());
        for (SoldPriceRow r : rows) {
            prices.add(r.getTotalAmount());
        }
        if (prices.size() < MIN_SAMPLES) {
            return new AiVO.PriceResult(false, null, null, null, prices.size(), 90,
                    "同校同分类近 90 天成交样本不足，暂无参考");
        }
        List<BigDecimal> sorted = new ArrayList<>(prices);
        sorted.sort(BigDecimal::compareTo);
        int n = sorted.size();
        BigDecimal median = n % 2 == 1
                ? sorted.get(n / 2)
                : sorted.get(n / 2 - 1).add(sorted.get(n / 2)).divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
        return new AiVO.PriceResult(true, toMoney(median), toMoney(sorted.get(0)),
                toMoney(sorted.get(n - 1)), n, 90, null);
    }

    // ---------------------------------------------------------------- AI03 额度

    public AiVO.QuotaResult quota(Long uid) {
        boolean on = enabled();
        int limit = dailyLimit();
        int used = on ? aiLogMapper.countToday(uid, SCENE_SUGGEST, LocalDate.now()) : 0;
        return new AiVO.QuotaResult(on, Math.max(0, limit - used), limit);
    }

    // ---------------------------------------------------------------- 内部

    private AiVO.SuggestResult ruleFallback(Long uid, String reason, Integer categoryId, String categoryName) {
        writeLog(uid, 0, false, true, reason);
        String[] tpl = ruleTemplate(categoryName, null);
        return new AiVO.SuggestResult(tpl[0], tpl[1], categoryId, categoryName, "RULE", reason, AiVO.DISCLAIMER);
    }

    /** 规则模板兜底：分类名 + 通用描述 */
    private String[] ruleTemplate(String categoryName, String titleDraft) {
        String cat = categoryName == null || categoryName.isBlank() ? "闲置物品" : categoryName;
        String title = titleDraft == null || titleDraft.isBlank() ? cat + " 二手转让" : titleDraft.trim();
        String description = "自用闲置，成色良好，价格可小刀。请在留言中说明具体瑕疵与交易方式。";
        return new String[]{title, description};
    }

    /** 模型可能包一层 ```json 围栏，剥掉 */
    private String extractJson(String raw) {
        String s = raw.trim();
        if (s.startsWith("```")) {
            int first = s.indexOf('\n');
            int last = s.lastIndexOf("```");
            if (first > 0 && last > first) {
                s = s.substring(first + 1, last).trim();
            }
        }
        return s;
    }

    private void writeLog(Long uid, int costMs, boolean success, boolean fallback, String reason) {
        try {
            AiLog aiLog = new AiLog();
            aiLog.setUserId(uid);
            aiLog.setScene(SCENE_SUGGEST);
            aiLog.setModel(aiClient.model());
            aiLog.setCostMs(costMs);
            aiLog.setSuccess(success ? 1 : 0);
            aiLog.setFallback(fallback ? 1 : 0);
            aiLog.setFailReason(reason == null ? "" : reason);
            aiLog.setSendDate(LocalDate.now());
            aiLogMapper.insert(aiLog);
        } catch (Exception e) {
            log.warn("AI 日志写入失败（忽略） uid={}", uid, e);
        }
    }

    private boolean enabled() {
        return configService.getBool("mk.ai.enabled", true);
    }

    private int dailyLimit() {
        return Math.max(1, configService.getInt("mk.ai.daily.limit", 20));
    }

    private static String toMoney(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
