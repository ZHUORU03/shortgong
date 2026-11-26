package com.campusmarket.common.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 平台服务费计算器 —— **纯静态、无状态、不读配置**。
 *
 * <p>费率与最低服务费由调用方从 {@code ct_config} 取（{@code mk.fee.rate} / {@code mk.fee.min}）后传入。
 * 这里刻意不做 Spring Bean、不注入 ConfigService：金额是资金链路的核心，
 * 必须能被单元测试用最直接的方式钉死，任何「读配置失败」都不该影响它的可测性。
 *
 * <h3>资金口径（不可改动，改动等于改商业模式）</h3>
 * <pre>
 * 买家实付 = 商品标价（平台不加价）
 * 服务费   = 向【卖家】收，费率 2%、最低 ¥0.50
 * 卖家实收 = 标价 - 服务费
 * 平台留存 = 服务费
 * </pre>
 *
 * <h3>公式</h3>
 * <pre>
 * fee    = rate &lt;= 0 ? 0 : min( max(标价 × rate, minFee), 标价 - 0.01 )
 * settle = 标价 - fee
 * </pre>
 *
 * <p>三个约束缺一不可，每一个都对应一次真实事故：
 * <ol>
 *   <li><b>max(..., minFee)</b>：小额单按比例算出来的服务费不够转账成本（¥0.10 起）</li>
 *   <li><b>min(..., 标价 - 0.01)</b>：不加这个上界，标价 ¥0.50 而最低服务费 ¥0.50 时
 *       会出现「卖家实收 0 元」——微信转账接口直接拒绝，资金卡在平台</li>
 *   <li><b>rate &lt;= 0 时 fee = 0</b>：运营把费率配成 0 想免服务费，若仍套 minFee
 *       就变成「免了费率却照收最低费」，与配置意图相反</li>
 * </ol>
 *
 * <h3>为什么没有「最低标价」配置键</h3>
 * <p>最低标价是 {@code max(0.20, minFee + 0.10)} <b>动态算</b>出来的。上一代项目把它写成常量
 * {@code MIN_PRODUCT_PRICE = 0.01}，后来最低服务费调到 ¥0.50，常量没跟着变，
 * 于是出现了「标价 ¥0.30 服务费 ¥0.50」的倒挂单。**这里绝不允许出现写死的价格下限。**
 */
public final class PlatformFeeCalculator {

    /** 标价绝对下限（与最低服务费无关的业务底线，防止 ¥0.01 刷单） */
    private static final BigDecimal MIN_PRICE_FLOOR = new BigDecimal("0.20");

    /** 卖家实收必须比标价少这么多，否则服务费吃掉全部货款 */
    private static final BigDecimal MIN_SETTLE_GAP = new BigDecimal("0.10");

    private static final BigDecimal CENT = new BigDecimal("0.01");

    private PlatformFeeCalculator() {
    }

    /**
     * 计算一笔交易的三段金额。
     *
     * @param totalPrice 商品标价（买家实付），必须 &gt; 0
     * @param rate       费率，0.02 表示 2%；null 或 &lt;= 0 视为免服务费
     * @param minFee     最低服务费，null 视为 0
     */
    public static FeeQuote quote(BigDecimal totalPrice, BigDecimal rate, BigDecimal minFee) {
        BigDecimal total = requirePrice(totalPrice);
        BigDecimal fee = fee(total, rate, minFee);
        BigDecimal settle = total.subtract(fee).setScale(2, RoundingMode.HALF_UP);
        return new FeeQuote(total, fee, settle);
    }

    /** 只算服务费（结算对账、后台试算用） */
    public static BigDecimal fee(BigDecimal totalPrice, BigDecimal rate, BigDecimal minFee) {
        BigDecimal total = requirePrice(totalPrice);

        // 免服务费：费率 <= 0 就是真的不收，不再叠加最低服务费
        if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) {
            return MoneyUtil.ZERO;
        }

        BigDecimal proportional = total.multiply(rate);
        BigDecimal floor = minFee == null ? BigDecimal.ZERO : minFee;
        BigDecimal raw = proportional.max(floor);

        // 上界：服务费最多吃到「标价 - 0.01」，保证卖家至少拿到 1 分钱
        BigDecimal cap = total.subtract(CENT);
        if (raw.compareTo(cap) > 0) {
            raw = cap;
        }

        BigDecimal fee = raw.setScale(2, RoundingMode.HALF_UP);
        return fee.compareTo(BigDecimal.ZERO) < 0 ? MoneyUtil.ZERO : fee;
    }

    /**
     * 最低可售价：低于它，卖家实收会低于微信转账下限 ¥0.10，钱转不出去。
     *
     * <p>刻意不用配置键：最低服务费一变，这个值必须跟着变，配成两个独立键迟早不一致。
     */
    public static BigDecimal minProductPrice(BigDecimal rate, BigDecimal minFee) {
        BigDecimal floor = minFee == null ? BigDecimal.ZERO : minFee;
        BigDecimal byFee = floor.add(MIN_SETTLE_GAP);
        return byFee.max(MIN_PRICE_FLOOR).setScale(2, RoundingMode.HALF_UP);
    }

    /** 发布/改价/上架/下单四个入口都要调它，漏掉任何一个都能把倒挂单放进生产 */
    public static boolean isPriceAllowed(BigDecimal price, BigDecimal rate, BigDecimal minFee) {
        if (price == null) {
            return false;
        }
        return price.compareTo(minProductPrice(rate, minFee)) >= 0;
    }

    private static BigDecimal requirePrice(BigDecimal totalPrice) {
        if (totalPrice == null || totalPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("商品标价必须大于 0，实际=" + totalPrice);
        }
        return totalPrice.setScale(2, RoundingMode.HALF_UP);
    }
}
