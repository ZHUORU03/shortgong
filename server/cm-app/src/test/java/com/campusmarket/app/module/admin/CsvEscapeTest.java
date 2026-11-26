package com.campusmarket.app.module.admin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * CSV 导出纯规则单测：公式注入防护 + RFC 4180 引号规则。
 *
 * <p>只测「不依赖数据库」的 {@code csvEscape}，保证 OWASP CSV Injection
 * 防护在无人值守时也能被守住（用户可控的 product_title 是注入入口）。
 */
class CsvEscapeTest {

    @Test
    @DisplayName("公式注入：= + - @ 开头前置单引号（Excel 惯例）")
    void formulaPrefixNeutralized() {
        // =HYPERLINK(...) 同时含逗号/双引号：先补前缀，再按 RFC 4180 整格包裹（Excel 单元格仍显示原文本）
        assertEquals("\"'=HYPERLINK(\"\"http://evil\"\",\"\"x\"\")\"",
                AdminOpsService.csvEscape("=HYPERLINK(\"http://evil\",\"x\")"));
        assertEquals("'+1+cmd|' /C calc'!D2", AdminOpsService.csvEscape("+1+cmd|' /C calc'!D2"));
        assertEquals("'-2+3", AdminOpsService.csvEscape("-2+3"));
        assertEquals("'@SUM(1)", AdminOpsService.csvEscape("@SUM(1)"));
    }

    @Test
    @DisplayName("控制字符：TAB / CR 开头同样前置单引号；LF 走引号规则")
    void controlCharsNeutralized() {
        assertEquals("'\t9)", AdminOpsService.csvEscape("\t9)"));
        assertEquals("'\rSUM", AdminOpsService.csvEscape("\rSUM"));
        // 换行不属于公式前缀，走标准引号包裹
        assertEquals("\"line1\nline2\"", AdminOpsService.csvEscape("line1\nline2"));
    }

    @Test
    @DisplayName("正文中间的 = + - @ 不受影响（只看首字符，避免误伤正常标题）")
    void onlyFirstCharMatters() {
        assertEquals("a=b+c", AdminOpsService.csvEscape("a=b+c"));
        assertEquals("9成新-自用", AdminOpsService.csvEscape("9成新-自用"));
        assertEquals("价格@优惠", AdminOpsService.csvEscape("价格@优惠"));
    }

    @Test
    @DisplayName("RFC 4180 引号规则保持不变：逗号/双引号/换行包裹，内部引号翻倍")
    void quotingRulesUnchanged() {
        assertEquals("\"a,b\"", AdminOpsService.csvEscape("a,b"));
        assertEquals("\"say \"\"hi\"\"\"", AdminOpsService.csvEscape("say \"hi\""));
        assertEquals("plain", AdminOpsService.csvEscape("plain"));
        assertEquals("", AdminOpsService.csvEscape(null));
        assertEquals("", AdminOpsService.csvEscape(""));
        // 注入前缀 + 特殊字符同时出现：先补前缀，再按引号规则包裹
        assertEquals("\"'=a,\"\"b\"\"\"", AdminOpsService.csvEscape("=a,\"b\""));
    }
}
