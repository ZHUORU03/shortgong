package com.campusmarket.common.money;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 元/分转换单测。
 *
 * <p>这是全项目最容易出「差 1 分」的地方：微信收发都是分（int），本地存的是元（DECIMAL(10,2)），
 * 每一次转换都在资金链路上。所以不仅测典型值，还要**逐分遍历**一段区间。
 */
class MoneyUtilTest {

    @Test
    @DisplayName("元转分：整元、带角分、最小可结算金额")
    void toFenTypical() {
        assertEquals(4500, MoneyUtil.toFen(new BigDecimal("45.00")));
        assertEquals(4500, MoneyUtil.toFen(new BigDecimal("45")));
        assertEquals(60, MoneyUtil.toFen(new BigDecimal("0.60")));
        assertEquals(1, MoneyUtil.toFen(new BigDecimal("0.01")));
        assertEquals(10, MoneyUtil.toFen(new BigDecimal("0.10")));
        assertEquals(30000, MoneyUtil.toFen(new BigDecimal("300.00")));
    }

    @Test
    @DisplayName("三位小数必须抛异常，不能静默截断")
    void toFenRejectsSubCent() {
        assertThrows(ArithmeticException.class, () -> MoneyUtil.toFen(new BigDecimal("45.005")));
        assertThrows(ArithmeticException.class, () -> MoneyUtil.toFen(new BigDecimal("0.001")));
    }

    @Test
    @DisplayName("空金额不能当 0 处理")
    void toFenRejectsNull() {
        assertThrows(ArithmeticException.class, () -> MoneyUtil.toFen(null));
    }

    @Test
    @DisplayName("分转元保留两位小数")
    void fromFen() {
        assertEquals(new BigDecimal("45.00"), MoneyUtil.fromFen(4500));
        assertEquals(new BigDecimal("0.60"), MoneyUtil.fromFen(60));
        assertEquals(new BigDecimal("0.00"), MoneyUtil.fromFen(0));
    }

    @Test
    @DisplayName("0.01 ~ 300.00 逐分往返转换必须无损")
    void roundTripEveryCent() {
        for (int fen = 1; fen <= 30_000; fen++) {
            BigDecimal yuan = MoneyUtil.fromFen(fen);
            assertEquals(fen, MoneyUtil.toFen(yuan), "往返丢失：" + yuan);
            // 序列化出来的字符串也必须是两位小数，不能出现 "45" 或 "45.0"
            assertEquals(yuan, new BigDecimal(MoneyUtil.toPlain(yuan)));
        }
    }
}
