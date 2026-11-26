package com.campusmarket.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 业务单号单测。
 *
 * <p>单号的唯一性最终靠库表唯一索引，但**格式**必须钉住：
 * 微信 {@code out_trade_no} 限 32 位且只允许字母数字，长度或字符集一变，
 * 微信侧会直接拒单，而本地测试完全看不出来（只有真调支付才暴露）。
 */
class BizNoGeneratorTest {

    @Test
    @DisplayName("订单号：CM 前缀 + 22 位 + 纯字母数字")
    void orderNoFormat() {
        String no = BizNoGenerator.orderNo();
        assertEquals(22, no.length(), "CM + 14 位时间 + 6 位随机 = 22");
        assertTrue(no.startsWith("CM"), "实际：" + no);
        assertTrue(no.matches("^[A-Za-z0-9]+$"), "微信 out_trade_no 只允许字母数字：" + no);
    }

    @Test
    @DisplayName("22 位仍远小于微信 32 位上限")
    void fitsWechatLimit() {
        assertTrue(BizNoGenerator.orderNo().length() <= 32);
    }

    @Test
    @DisplayName("连续生成一万个不重复（同一秒内也不会大量碰撞）")
    void noCollisionInBurst() {
        Set<String> seen = new HashSet<>(20_000);
        for (int i = 0; i < 10_000; i++) {
            String no = BizNoGenerator.orderNo();
            assertTrue(seen.add(no), "出现重复单号：" + no);
        }
    }

    @Test
    @DisplayName("确定性构造：同一时间与序号必须得到同一单号（供单测与回放）")
    void buildIsDeterministic() {
        LocalDateTime time = LocalDateTime.of(2026, 10, 25, 20, 31, 55);
        assertEquals("CM20261025203155000007", BizNoGenerator.build("CM", time, 7));
        assertEquals("CM20261025203155000007", BizNoGenerator.build("CM", time, 7));
    }

    @Test
    @DisplayName("序号越界按取模，不抛异常——随机数只用于错开，不值得让下单失败")
    void buildWrapsSeq() {
        LocalDateTime time = LocalDateTime.of(2026, 10, 25, 20, 31, 55);
        assertEquals("CM20261025203155000000", BizNoGenerator.build("CM", time, 1_000_000));
        assertEquals("CM20261025203155000001", BizNoGenerator.build("CM", time, -999_999));
    }

    @Test
    @DisplayName("前缀必须两位字母")
    void prefixMustBeTwoChars() {
        LocalDateTime time = LocalDateTime.now();
        assertThrows(IllegalArgumentException.class, () -> BizNoGenerator.build("C", time, 1));
        assertThrows(IllegalArgumentException.class, () -> BizNoGenerator.build("CMX", time, 1));
        assertThrows(IllegalArgumentException.class, () -> BizNoGenerator.build(null, time, 1));
    }

    @Test
    @DisplayName("时间不能为空")
    void timeRequired() {
        assertThrows(IllegalArgumentException.class, () -> BizNoGenerator.build("CM", null, 1));
    }
}
