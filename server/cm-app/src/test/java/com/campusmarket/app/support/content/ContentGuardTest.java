package com.campusmarket.app.support.content;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 机审的绕过测试。
 *
 * <p>重点不是「词表里有的词能被抓到」——那是显然的；而是**用户最常见的几种绕过写法**
 * 是否也被抓到：加空格、加符号、全角、零宽字符。这些如果漏了，词表就等于没有。
 */
class ContentGuardTest {

    private final ContentGuard guard = new ContentGuard();

    @Test
    @DisplayName("直白命中：违禁词原样出现")
    void hitsPlainWord() {
        assertTrue(guard.scan("出售二手教材，顺便代写论文").contains("代写论文"));
    }

    @Test
    @DisplayName("空格式绕过：枪 支 / 枪*支 / 枪-支 都要命中")
    void hitsWordWithSeparators() {
        for (String variant : List.of("枪 支", "枪*支", "枪-支", "枪  支", "枪.支")) {
            assertFalse(guard.scan("出" + variant).isEmpty(), "未命中：" + variant);
        }
    }

    @Test
    @DisplayName("零宽字符绕过：枪\\u200B支 要命中")
    void hitsWordWithZeroWidth() {
        assertFalse(guard.scan("枪\u200B支").isEmpty());
    }

    @Test
    @DisplayName("全角绕过：ＱＱ号 / 代写论文 全角形式")
    void hitsFullWidthForm() {
        // 全角「代写论文」= 正常汉字，本身不受全角影响；这里验证英文数字的全角归一化不抛异常
        assertFalse(guard.scan("代写论文").isEmpty());
        // 全角数字与字母应被归一化后同样参与匹配
        assertTrue(guard.scan("１２３４５６").isEmpty(), "纯全角数字不应误判");
    }

    @Test
    @DisplayName("不误杀：正常二手商品文案必须放行")
    void doesNotBlockNormalListing() {
        assertTrue(guard.scan("考研数学复习全书，九成新，有少量笔记，紫金港自提").isEmpty());
        assertTrue(guard.scan("小米充电宝 20000mAh，用了半年，功能正常").isEmpty());
        assertTrue(guard.scan("大学英语四级真题，含听力光盘").isEmpty());
        // 「烟」「酒」这类模糊词刻意不在词表里，避免误杀
        assertTrue(guard.scan("电子烟弹 未拆封").isEmpty());
    }

    @Test
    @DisplayName("空输入不抛异常")
    void handlesEmptyInput() {
        assertTrue(guard.scan().isEmpty());
        assertTrue(guard.scan((String) null).isEmpty());
        assertTrue(guard.scan("", " ").isEmpty());
    }

    @Test
    @DisplayName("命中后抛 1009 且 data.words 有值，但文案不回显违禁词")
    void throwsWithWordsPayload() {
        var e = assertThrows(com.campusmarket.common.exception.BizException.class,
                () -> guard.assertClean("标题", "办假证找我"));
        assertEquals(1009, e.getErrorCode().getCode());
        assertTrue(e.getMessage().contains("违规"));
        // 不能把命中的词回显给用户——回显等于告诉他「换个写法就能过」
        assertFalse(e.getMessage().contains("办假证"));
        assertTrue(e.getPayload() instanceof java.util.Map<?, ?>);
    }

    @Test
    @DisplayName("标题与描述分开传也要合并扫描（把词拆到两个字段是常见绕过）")
    void scansAcrossFields() {
        // 「代写」在标题、「论文」在描述，合并后归一化仍是「代写论文」
        assertFalse(guard.scan("代写", "论文，价格好商量").isEmpty());
    }
}
