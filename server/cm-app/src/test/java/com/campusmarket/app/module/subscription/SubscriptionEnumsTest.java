package com.campusmarket.app.module.subscription;

import com.campusmarket.common.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 订阅域纯规则单测：类型映射、type 解析、模板键归一化。
 */
class SubscriptionEnumsTest {

    @Test
    @DisplayName("订阅类型映射：4 类齐全，未知码值返回 null（不误判成关键词/分类）")
    void typeMapping() {
        assertEquals(SubscriptionEnums.Type.KEYWORD, SubscriptionEnums.Type.of(1));
        assertEquals(SubscriptionEnums.Type.CATEGORY, SubscriptionEnums.Type.of(2));
        assertEquals(SubscriptionEnums.Type.PRICE_DROP, SubscriptionEnums.Type.of(3));
        assertEquals(SubscriptionEnums.Type.WANTED_HIT, SubscriptionEnums.Type.of(4));
        assertNull(SubscriptionEnums.Type.of(null));
        assertNull(SubscriptionEnums.Type.of(99));
    }

    @Test
    @DisplayName("type 入参：只接受 KEYWORD/CATEGORY，收藏降价/求购命中与非法值都拒")
    void typeParse() {
        assertEquals(SubscriptionEnums.Type.KEYWORD, SubscriptionEnums.parseType("KEYWORD"));
        assertEquals(SubscriptionEnums.Type.CATEGORY, SubscriptionEnums.parseType("category"));

        // 收藏降价/求购命中不能通过订阅 API 创建
        assertThrows(BizException.class, () -> SubscriptionEnums.parseType("PRICE_DROP"));
        assertThrows(BizException.class, () -> SubscriptionEnums.parseType("WANTED_HIT"));
        assertThrows(BizException.class, () -> SubscriptionEnums.parseType("FOO"));
        assertThrows(BizException.class, () -> SubscriptionEnums.parseType(null));
        assertThrows(BizException.class, () -> SubscriptionEnums.parseType(""));
    }

    @Test
    @DisplayName("模板键归一化：trim+大写，7 个合法键全过，非法抛 1001")
    void templateKeyNormalize() {
        assertEquals("PAY_SUCCESS", SubscriptionEnums.normalizeTemplateKey("pay_success"));
        assertEquals("PRICE_DROP", SubscriptionEnums.normalizeTemplateKey(" PRICE_DROP "));
        assertEquals("WANTED_HIT", SubscriptionEnums.normalizeTemplateKey("wanted_hit"));
        assertEquals("SETTLE_ARRIVE", SubscriptionEnums.normalizeTemplateKey("SETTLE_ARRIVE"));
        assertEquals("TO_CONFIRM", SubscriptionEnums.normalizeTemplateKey("TO_CONFIRM"));
        assertEquals("REFUND_RESULT", SubscriptionEnums.normalizeTemplateKey("REFUND_RESULT"));
        assertEquals("NEW_PRODUCT", SubscriptionEnums.normalizeTemplateKey("NEW_PRODUCT"));

        assertThrows(BizException.class, () -> SubscriptionEnums.normalizeTemplateKey("FOO"));
        assertThrows(BizException.class, () -> SubscriptionEnums.normalizeTemplateKey(null));
        assertThrows(BizException.class, () -> SubscriptionEnums.normalizeTemplateKey(""));
    }
}
