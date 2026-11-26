package com.campusmarket.app.module.trade.order;

import com.campusmarket.app.module.trade.refund.RefundService;
import com.campusmarket.app.module.trade.settle.SettlementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 交易域的兜底扫描：超时未支付关单、到点自动确认收货、结算重试、退款超时自动同意、退款中兜底对账。
 *
 * <p>为什么「惰性处理」（用户查单/重新支付/点刷新时逐个处理）还需要这个定时任务：
 * 用户付到一半直接关掉小程序的订单，没有任何人会去触发它——商品就永远停在「交易中」，
 * 卖家也卖不出去；买家收了货再也没打开小程序的订单，卖家的钱永远到不了账。
 * 定时任务不是为了准确，是为了**最终一致**。
 *
 * <p>间隔取 60 秒而不是 {@code mk.order.scan.interval.seconds} 的直接值：
 * {@code @Scheduled} 在注解里就要确定周期，读不到数据库配置。60 秒对「商品被占多久」的
 * 业务影响可以忽略（买家支付时限本身是 30 分钟），把可调项留在 batch 大小上更实际。
 * 退款对账同理：阈值 {@code mk.refund.stale.minutes} 落数据库配置，轮询间隔固定 10 分钟。
 *
 * <p>多实例部署时会同时跑，不需要分布式锁：所有推进都是 CAS，
 * 只有一个实例真正生效，其余影响 0 行直接跳过。
 */
@Component
public class OrderScanJob {

    private static final Logger log = LoggerFactory.getLogger(OrderScanJob.class);

    /** 单批上限：控制在 200，避免一次锁太多行把下单请求挤住 */
    private static final int BATCH = 200;

    private final OrderService orderService;
    private final SettlementService settlementService;
    private final RefundService refundService;

    public OrderScanJob(OrderService orderService, SettlementService settlementService,
                        RefundService refundService) {
        this.orderService = orderService;
        this.settlementService = settlementService;
        this.refundService = refundService;
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 60_000)
    public void closeExpiredOrders() {
        try {
            int closed = orderService.closeExpiredBatch(BATCH);
            if (closed > 0) {
                log.info("超时订单扫描：关闭 {} 笔", closed);
            }
        } catch (RuntimeException e) {
            // 定时任务抛异常会被 Spring 静默吞掉一次，但连续失败就再也不跑了；
            // 这里自己吃掉异常，保证下一轮照常执行
            log.error("超时订单扫描失败", e);
        }
    }

    /**
     * 72 小时到点自动确认收货。
     *
     * <p>错开 15 秒启动、独立成方法：它和关单是两件互不相关的事，
     * 合在一起会让「关单失败」连带「自动确认也不跑」。
     */
    @Scheduled(initialDelay = 45_000, fixedDelay = 60_000)
    public void autoConfirmOrders() {
        try {
            int confirmed = orderService.autoConfirmBatch(BATCH);
            if (confirmed > 0) {
                log.info("自动确认收货：{} 笔", confirmed);
            }
        } catch (RuntimeException e) {
            log.error("自动确认收货扫描失败", e);
        }
    }

    /**
     * 结算重试与对账。
     *
     * <p>间隔 120 秒：微信转账的重试间隔最短是 10 分钟，跑太勤只是空转；
     * 但「待确认收款超 24h 被微信关单」需要及时发现，2 分钟的粒度足够。
     */
    @Scheduled(initialDelay = 75_000, fixedDelay = 120_000)
    public void retrySettlements() {
        try {
            int handled = settlementService.retryBatch(BATCH);
            if (handled > 0) {
                log.info("结算兜底扫描：处理 {} 笔", handled);
            }
        } catch (RuntimeException e) {
            log.error("结算兜底扫描失败", e);
        }
    }

    /**
     * 退款超时自动同意（卖家 48 小时未处理）。
     *
     * <p>独立方法、错开启动：退款与关单/结算互不相关，一个失败不该拖累另一个。
     */
    @Scheduled(initialDelay = 90_000, fixedDelay = 60_000)
    public void autoAgreeRefunds() {
        try {
            int agreed = refundService.autoAgreeBatch(BATCH);
            if (agreed > 0) {
                log.info("退款超时自动同意：{} 笔", agreed);
            }
        } catch (RuntimeException e) {
            log.error("退款超时自动同意扫描失败", e);
        }
    }

    /**
     * 退款中兜底对账：本地「退款中(2)」超过阈值（{@code mk.refund.stale.minutes}，默认 30 分钟）
     * 的退款单，逐单调微信查单推进（到账/在途/转仲裁）。
     *
     * <p>为什么必须有这个任务：退款到账只认回调，而回调会丢（网络故障/服务重启/证书过期）。
     * 结算域有 retryBatch 兜底，退款域之前没有——回调一丢，单子永久卡「退款中」，
     * 买家钱不到账、订单卡死。查询推进与真实回调并发完全幂等（全 CAS），多实例同跑也安全。
     *
     * <p>间隔 10 分钟：出账后微信侧处理通常 1~5 分钟，30 分钟阈值 + 10 分钟轮询意味着
     * 最坏 40 分钟内把丢失的回调补上——对「钱在路上」的等待场景足够。
     */
    @Scheduled(initialDelay = 105_000, fixedDelay = 600_000)
    public void scanStaleRefunding() {
        try {
            int handled = refundService.syncStaleRefundingBatch(BATCH);
            if (handled > 0) {
                log.info("退款兜底对账：处理 {} 笔", handled);
            }
        } catch (RuntimeException e) {
            log.error("退款兜底对账扫描失败", e);
        }
    }
}
