package com.campusmarket.common.money;

import java.math.BigDecimal;

/**
 * 一笔交易的金额拆分结果。
 *
 * @param total  买家实付 = 商品标价（平台不加价）
 * @param fee    平台服务费（**向卖家收**）
 * @param settle 卖家实收 = total - fee
 */
public record FeeQuote(BigDecimal total, BigDecimal fee, BigDecimal settle) {

    /** 恒成立：total = fee + settle。对应库表 CHECK 约束 ck_amount_consistency */
    public boolean isConsistent() {
        return MoneyUtil.eq(total, fee.add(settle));
    }
}
