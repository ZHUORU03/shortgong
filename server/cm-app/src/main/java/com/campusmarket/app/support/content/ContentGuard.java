package com.campusmarket.app.support.content;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 发布内容机审（接口说明书 §4.3 P09「机审同步执行」）。
 *
 * <p><b>这是「拦明显违规」的下限，不是内容安全方案的替代品</b>：不接第三方审核接口、
 * 不做图片识别、不做语义判断。真上线前的正确做法是接微信内容安全接口
 * （{@code msgSecCheck} / {@code mediaCheckAsync}）——那是另一个决策（要 AppSecret 调额度、
 * 要处理异步回调、要人工复审队列），不能塞在编码档里顺手做。
 *
 * <p>当前实现的价值：把「代写论文」「办假证」「出售银行卡」这类在校园场景里真实会出现、
 * 且后台必然要删的帖子挡在入库之前，减少违规内容的生产环境留存时间。
 *
 * <p><b>匹配前归一化</b>：去掉空白与常见分隔符、全角转半角、转小写。
 * 否则「枪 支」「枪*支」「ＱＱ」都能绕过——这是最便宜也最有效的绕过方式，必须堵住。
 */
@Component
public class ContentGuard {

    /**
     * 违禁词表。**只放明确该拦、且几乎不会出现在正常二手交易里**的词。
     *
     * <p>误杀的代价比漏放高：用户被拦一次就去别的平台了。所以「烟」「酒」「刀」这类
     * 模糊词一个都不放，只放组合明确的。词表变动走代码发版，不做后台可配——
     * 一旦可配，运营改错一个词就能把全站发布卡死，而且排查时没人会想到是词库问题。
     */
    private static final Set<String> BANNED = Set.of(
            // 学术不端
            "代写论文", "代写作业", "代考", "论文代写", "替考", "代刷课", "刷网课",
            // 证件与金融
            "办假证", "假证", "证件代办", "身份证买卖", "银行卡出售", "出售银行卡",
            "信用卡套现", "洗钱", "跑分平台",
            // 违禁品
            "枪支", "弹药", "仿真枪", "管制刀具", "毒品", "冰毒", "大麻", "摇头丸",
            "迷药", "催情", "窃听器", "定位器", "处方药", "野生动物制品",
            // 违法违规服务
            "色情", "裸聊", "赌博", "博彩", "私彩", "外围女", "援交", "招嫖"
    );

    /** 归一化时丢弃的字符：空白、常见分隔符与零宽字符（防止「枪\u200B支」绕过） */
    private static final Set<Character> NOISE = Set.of(
            ' ', '\t', '\n', '\r', '*', '.', '-', '_', '/', '\\', '|', '~', '·', '。', '，',
            '\u3000', '\u200B', '\u200C', '\u200D', '\uFEFF'
    );

    /**
     * 扫描文本，返回命中的违禁词（已去重、保持出现顺序）。空列表表示通过。
     */
    public List<String> scan(String... texts) {
        if (texts == null || texts.length == 0) {
            return List.of();
        }
        StringBuilder sb = new StringBuilder(256);
        for (String text : texts) {
            if (text != null) {
                sb.append(text);
            }
        }
        String normalized = normalize(sb.toString());
        if (normalized.isEmpty()) {
            return List.of();
        }

        Set<String> hits = new LinkedHashSet<>();
        for (String word : BANNED) {
            if (normalized.contains(word)) {
                hits.add(word);
            }
        }
        return new ArrayList<>(hits);
    }

    /**
     * 命中即抛 {@code 1009}，并把命中词放进 {@code data.words} 供前端标红。
     *
     * @throws BizException 内容违规
     */
    public void assertClean(String... texts) {
        List<String> hits = scan(texts);
        if (!hits.isEmpty()) {
            // 文案不回显违禁词本身：回显等于告诉发帖人「换个词就能过」
            throw BizException.withPayload(ErrorCode.CONTENT_REJECTED,
                    "内容包含违规信息，请修改后重试", java.util.Map.of("words", hits));
        }
    }

    /** 全角转半角 + 去噪 + 小写 */
    private static String normalize(String raw) {
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (NOISE.contains(c)) {
                continue;
            }
            // 全角 ASCII（！-～）映射到半角，Ｑ→Q、１→1
            if (c >= '\uFF01' && c <= '\uFF5E') {
                c = (char) (c - 0xFEE0);
            }
            out.append(c);
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }
}
