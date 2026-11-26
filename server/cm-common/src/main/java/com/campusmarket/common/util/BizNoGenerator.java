package com.campusmarket.common.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 业务编号生成。
 *
 * <p>规则：2 位业务前缀 + 14 位时间（yyyyMMddHHmmss）+ 6 位序号 = **22 字符**。
 *
 * <p><b>为什么时间是 14 位而不是 12 位</b>：12 位（yyMMddHHmmss）只能用到 2099 年，
 * 但真正的原因是人工排障——客服拿到 {@code CM20261025...} 能直接看出是哪天下的单，
 * 拿到 {@code CM261025...} 还要自己脑补世纪。
 *
 * <h3>为什么末 6 位是「进程内自增」而不是随机数</h3>
 * 一开始写的是随机数（契约示例里是 3 位随机），单元测试立刻抓到了问题：
 * <b>随机数在同一秒内是生日问题</b>——6 位随机、同秒 1 万单时，期望碰撞约 50 次；
 * 3 位随机、同秒 20 单时碰撞率约 17%。而「同秒大量生成」恰恰发生在下课高峰，
 * 也是下单最热的那几秒，重试的代价最高。
 *
 * <p>改成 {@code AtomicInteger} 自增后，<b>单进程内同秒绝不重复</b>（上限每秒 100 万单）。
 * 起始值随机，是为了让「两台机器同时启动」时序列错开，降低跨实例碰撞概率；
 * 真正的最终防线仍是库表 {@code uk_order_no} / {@code uk_out_trade_no} 唯一索引
 * ——本项目单机部署，跨实例碰撞只在滚动发布的那几秒可能出现。
 *
 * <p>22 字符距微信 {@code out_trade_no} 的 32 字符上限仍有富余。
 */
public final class BizNoGenerator {

    private static final DateTimeFormatter TIME_PART = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /** 6 位序号空间 */
    private static final int SEQ_SPACE = 1_000_000;

    /** 进程内序号。起始随机：多实例同时启动时错开，配合唯一索引足以覆盖所有场景 */
    private static final java.util.concurrent.atomic.AtomicInteger SEQ =
            new java.util.concurrent.atomic.AtomicInteger(ThreadLocalRandom.current().nextInt(SEQ_SPACE));

    /** 订单号：CM + 时间 + 序号 */
    public static final String PREFIX_ORDER = "CM";
    /** 微信支付商户订单号：WX + 时间 + 序号（与 order_no 分开，退款/对账时两者要能各自定位） */
    public static final String PREFIX_TRADE = "WX";
    /** 退款单号 */
    public static final String PREFIX_REFUND = "RF";
    /** 商家转账单号 */
    public static final String PREFIX_SETTLE = "ST";

    private BizNoGenerator() {
    }

    public static String orderNo() {
        return next(PREFIX_ORDER);
    }

    public static String tradeNo() {
        return next(PREFIX_TRADE);
    }

    public static String refundNo() {
        return next(PREFIX_REFUND);
    }

    public static String settleNo() {
        return next(PREFIX_SETTLE);
    }

    /**
     * 生成新单号。<b>进程内同秒绝不重复</b>，靠 6 位自增序号；跨实例由库表唯一索引兜底。
     */
    public static String next(String prefix) {
        int seq = SEQ.getAndUpdate(current -> current >= SEQ_SPACE - 1 ? 0 : current + 1);
        return build(prefix, LocalDateTime.now(), seq);
    }

    /**
     * 确定性构造，给单测用（验证格式与长度，不依赖随机）。
     *
     * @param seq 0 ~ 999999，超出按取模处理
     */
    public static String build(String prefix, LocalDateTime time, int seq) {
        if (prefix == null || prefix.length() != 2) {
            throw new IllegalArgumentException("编号前缀必须是 2 位字母，实际=" + prefix);
        }
        if (time == null) {
            throw new IllegalArgumentException("时间不能为空");
        }
        return prefix + TIME_PART.format(time) + String.format("%06d", Math.floorMod(seq, 1_000_000));
    }
}
