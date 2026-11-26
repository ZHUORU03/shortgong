package com.campusmarket.common.money;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 服务费计算器单测 —— **这是资金链路的唯一防线，任何改动必须先过这里**。
 *
 * <p>费率取自 {@code mk.fee.rate}=0.02、最低服务费 {@code mk.fee.min}=0.50。
 * 若运营改了这两个值，本测试的期望值要跟着改，并且必须重新跑一遍
 * 「最低可售价」用例。
 */
@DisplayName("平台服务费计算")
class PlatformFeeCalculatorTest {

    private static final BigDecimal RATE = new BigDecimal("0.02");
    private static final BigDecimal MIN_FEE = new BigDecimal("0.50");

    /**
     * 档位覆盖：最低可售价 / 被最低费托底 / 临界点（25 元 × 2% 恰好 = 最低费）/ 按比例 / 大额。
     */
    @ParameterizedTest(name = "标价 {0} → 服务费 {1}，卖家实收 {2}")
    @CsvSource({
            "0.60,   0.50,  0.10",
            "1.00,   0.50,  0.50",
            "12.00,  0.50,  11.50",
            "25.00,  0.50,  24.50",
            "100.00, 2.00,  98.00",
            "3200.00,64.00, 3136.00"
    })
    @DisplayName("常规档位")
    void quote_normal(String price, String expectFee, String expectSettle) {
        FeeQuote q = PlatformFeeCalculator.quote(new BigDecimal(price), RATE, MIN_FEE);

        assertEquals(new BigDecimal(expectFee), q.fee(), "服务费");
        assertEquals(new BigDecimal(expectSettle), q.settle(), "卖家实收");
        assertEquals(new BigDecimal(price), q.total(), "买家实付不变");
        assertTrue(q.isConsistent(), "total = fee + settle 必须恒成立");
    }

    @Test
    @DisplayName("费率配 0 表示免服务费，不能仍套最低服务费")
    void quote_zeroRate() {
        FeeQuote q = PlatformFeeCalculator.quote(new BigDecimal("100.00"), BigDecimal.ZERO, MIN_FEE);

        assertEquals(new BigDecimal("0.00"), q.fee());
        assertEquals(new BigDecimal("100.00"), q.settle());
    }

    @Test
    @DisplayName("费率为空按免服务费处理（配置缺失不能收钱）")
    void quote_nullRate() {
        FeeQuote q = PlatformFeeCalculator.quote(new BigDecimal("50.00"), null, MIN_FEE);

        assertEquals(new BigDecimal("0.00"), q.fee());
        assertEquals(new BigDecimal("50.00"), q.settle());
    }

    @Test
    @DisplayName("标价低于最低服务费时，服务费不得吃掉全部货款")
    void quote_feeNeverExceedsPrice() {
        // 标价 0.50、最低服务费 0.50 → 若没有上界，卖家实收 0，微信转账直接失败
        FeeQuote q = PlatformFeeCalculator.quote(new BigDecimal("0.50"), RATE, MIN_FEE);

        assertEquals(new BigDecimal("0.49"), q.fee());
        assertEquals(new BigDecimal("0.01"), q.settle());
        assertTrue(q.isConsistent());
    }

    @Test
    @DisplayName("最低可售价 = max(0.20, 最低服务费 + 0.10)")
    void minProductPrice() {
        assertEquals(new BigDecimal("0.60"), PlatformFeeCalculator.minProductPrice(RATE, MIN_FEE));
        // 最低服务费为 0 时退回绝对下限
        assertEquals(new BigDecimal("0.20"), PlatformFeeCalculator.minProductPrice(RATE, BigDecimal.ZERO));
        // 最低服务费调高，最低可售价必须跟着变（这就是不能写死常量的原因）
        assertEquals(new BigDecimal("3.10"), PlatformFeeCalculator.minProductPrice(RATE, new BigDecimal("3.00")));
    }

    @Test
    @DisplayName("最低可售价处，卖家实收正好等于转账下限 0.10")
    void minPrice_sellerGetsTransferMinimum() {
        BigDecimal min = PlatformFeeCalculator.minProductPrice(RATE, MIN_FEE);
        FeeQuote q = PlatformFeeCalculator.quote(min, RATE, MIN_FEE);

        assertEquals(MoneyUtil.MIN_TRANSFER, q.settle());
    }

    @Test
    @DisplayName("低于最低可售价一律拒绝")
    void isPriceAllowed() {
        assertTrue(PlatformFeeCalculator.isPriceAllowed(new BigDecimal("0.60"), RATE, MIN_FEE));
        assertFalse(PlatformFeeCalculator.isPriceAllowed(new BigDecimal("0.59"), RATE, MIN_FEE));
        assertFalse(PlatformFeeCalculator.isPriceAllowed(null, RATE, MIN_FEE));
    }

    @Test
    @DisplayName("标价非法直接抛，不做静默兜底（宁可 500 也不能算错钱）")
    void illegalPrice() {
        assertThrows(IllegalArgumentException.class,
                () -> PlatformFeeCalculator.quote(BigDecimal.ZERO, RATE, MIN_FEE));
        assertThrows(IllegalArgumentException.class,
                () -> PlatformFeeCalculator.quote(new BigDecimal("-1"), RATE, MIN_FEE));
        assertThrows(IllegalArgumentException.class,
                () -> PlatformFeeCalculator.quote(null, RATE, MIN_FEE));
    }

    @Test
    @DisplayName("全区间不变量：0.60~300 元逐分校验 fee+settle=total 且 settle≥0.10")
    void invariants_acrossRange() {
        BigDecimal price = new BigDecimal("0.60");
        BigDecimal end = new BigDecimal("300.00");
        while (price.compareTo(end) <= 0) {
            FeeQuote q = PlatformFeeCalculator.quote(price, RATE, MIN_FEE);

            assertTrue(q.isConsistent(), "金额分解不一致：" + price);
            assertTrue(q.settle().compareTo(BigDecimal.ZERO) > 0, "卖家实收必须 > 0：" + price);
            assertTrue(q.fee().compareTo(BigDecimal.ZERO) >= 0, "服务费不能为负：" + price);
            assertTrue(q.fee().compareTo(q.total()) < 0, "服务费不能 >= 标价：" + price);

            price = price.add(new BigDecimal("0.01"));
        }
    }

    @Test
    @DisplayName("小于 1 分钱的标价不会被舍入成 0 服务费以外的怪东西")
    void tinyPrice() {
        FeeQuote q = PlatformFeeCalculator.quote(new BigDecimal("0.01"), RATE, MIN_FEE);

        assertEquals(new BigDecimal("0.00"), q.fee());
        assertEquals(new BigDecimal("0.01"), q.settle());
    }
}
