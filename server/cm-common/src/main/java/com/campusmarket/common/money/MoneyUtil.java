package com.campusmarket.common.money;

import java.math.BigDecimal;

/**
 * 金额工具。**全项目金额只用 BigDecimal，禁止 double/float**。
 *
 * <p>对外序列化时统一走 {@link #toPlain(BigDecimal)} 输出两位小数字符串（"45.00"），
 * 前端不做任何金额运算——前端算钱必然出现 0.1+0.2=0.30000000000000004。
 */
public final class MoneyUtil {

    /** 微信商家转账单笔最低金额 */
    public static final BigDecimal MIN_TRANSFER = new BigDecimal("0.10");

    /** 退款最小金额 */
    public static final BigDecimal MIN_REFUND = new BigDecimal("0.01");

    public static final BigDecimal ZERO = new BigDecimal("0.00");

    private MoneyUtil() {
    }

    /** 统一两位小数，四舍五入（HALF_UP，不是银行家舍入） */
    public static BigDecimal scale2(BigDecimal value) {
        return value == null ? null : value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** 序列化用：null → null，其余输出 "12.30" 这种两位小数字符串 */
    public static String toPlain(BigDecimal value) {
        return value == null ? null : scale2(value).toPlainString();
    }

    public static BigDecimal of(String value) {
        return new BigDecimal(value);
    }

    public static boolean isPositive(BigDecimal value) {
        return value != null && value.compareTo(BigDecimal.ZERO) > 0;
    }

    /** 比较用：避免 scale 不同导致 equals 为 false（0.50 vs 0.5） */
    public static boolean eq(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.compareTo(b) == 0;
    }

    /**
     * 元 → 分。微信所有金额字段都是「分」，且是 {@code int}。
     *
     * <p><b>必须用 {@code movePointRight} + {@code intValueExact}</b>：
     * {@code yuan.multiply(100).intValue()} 在 45.00 上无害，但遇到 {@code 45.005}
     * 会静默截断成 4500（少收半分）；{@code intValueExact} 则直接抛异常，
     * 让「不该出现的三位小数」在测试里就暴露，而不是变成对账差 1 分。
     *
     * @throws ArithmeticException 金额有超过两位的小数，或超出 int 范围
     */
    public static int toFen(BigDecimal yuan) {
        if (yuan == null) {
            throw new ArithmeticException("金额不能为空");
        }
        return yuan.movePointRight(2).intValueExact();
    }

    /** 分 → 元（两位小数）。用于把微信回调的分转回本地 DECIMAL 口径 */
    public static BigDecimal fromFen(int fen) {
        return BigDecimal.valueOf(fen).movePointLeft(2).setScale(2, java.math.RoundingMode.UNNECESSARY);
    }
}
