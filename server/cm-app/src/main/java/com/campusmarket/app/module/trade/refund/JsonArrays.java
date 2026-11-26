package com.campusmarket.app.module.trade.refund;

import java.util.ArrayList;
import java.util.List;

/**
 * 极简 JSON 字符串数组解析，专供 {@code ct_refund.evidence} 字段使用。
 *
 * <p>为什么不用 Jackson：证据图 URL 是受控输入（已过 {@code normalizeEvidence} 校验，
 * 只可能是站内路径或 http(s) 地址，不含转义引号以外的复杂 JSON），
 * 一个 30 行的手写解析器足够且零依赖。用完整 JSON 库解析一个「必然是字符串数组」的字段，
 * 属于用大炮打蚊子，还引入了「URL 里恰好有个反斜杠导致解析失败」的整类边界问题。
 */
final class JsonArrays {

    private JsonArrays() {
    }

    static List<String> parse(String json) {
        String trimmed = json.trim();
        List<String> result = new ArrayList<>();
        if (!trimmed.startsWith("[") || !trimmed.endsWith("]")) {
            return result;
        }
        int i = 1;
        int n = trimmed.length() - 1;
        while (i < n) {
            // 跳过空白与逗号
            while (i < n && (trimmed.charAt(i) == ',' || Character.isWhitespace(trimmed.charAt(i)))) {
                i++;
            }
            if (i >= n) {
                break;
            }
            if (trimmed.charAt(i) != '"') {
                return result; // 非字符串元素，放弃解析返回已解析部分
            }
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < n) {
                char c = trimmed.charAt(i);
                if (c == '\\' && i + 1 < n) {
                    sb.append(trimmed.charAt(i + 1));
                    i += 2;
                    continue;
                }
                if (c == '"') {
                    i++;
                    break;
                }
                sb.append(c);
                i++;
            }
            result.add(sb.toString());
        }
        return result;
    }
}
