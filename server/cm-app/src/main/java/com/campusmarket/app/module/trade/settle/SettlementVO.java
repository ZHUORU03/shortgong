package com.campusmarket.app.module.trade.settle;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 结算域响应体，字段与 openapi {@code SettlementCard / SettlementPage / SettlementSummary /
 * SettlementSyncResp} 逐字对齐。
 *
 * <p>两条与资金展示有关的约定：
 * <ol>
 *   <li>{@code amount} 是**卖家实收**（已扣服务费），{@code totalAmount} 是成交价，
 *       两者必须同时给：只有实收会让卖家问「我那 0.9 元去哪了」；</li>
 *   <li>{@code packageInfo} 只在「待确认收款」时有值，前端拿它拉起
 *       {@code wx.requestMerchantTransfer}。其余状态下为 {@code null}，
 *       前端据此决定是否渲染「去收款」按钮——不给过期 package 让用户白点一次。</li>
 * </ol>
 */
public final class SettlementVO {

    private SettlementVO() {
    }

    public record Card(String billNo, String orderNo, String productTitle,
                       BigDecimal totalAmount, BigDecimal platformFee, BigDecimal amount,
                       String status, String statusText, String packageInfo,
                       LocalDateTime expireAt, LocalDateTime createdAt) {
    }

    public record Page(List<Card> list, String nextCursor, boolean hasMore) {
    }

    /**
     * @param waitConfirmCount 「待确认收款」的单数（PRD 要求在「我的收入」上高亮）
     * @param needSetupReceive 卖家还不具备收款能力（没有微信标识），前端展示开通引导
     */
    public record Summary(BigDecimal totalArrived, BigDecimal pendingAmount,
                          int waitConfirmCount, boolean needSetupReceive) {
    }

    public record Sync(String status, LocalDateTime arriveAt, int retryCount) {
    }
}
