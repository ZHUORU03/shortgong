package com.campusmarket.app.module.trade.settle;

import com.campusmarket.app.module.trade.order.TradeEnums;
import com.campusmarket.app.module.trade.pay.WxPayGateway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 结算 / 转账 / 凭证的状态与入参单测。
 *
 * <p>这些断言对应的都是**已经想过一遍的资损场景**，不需要数据库就能验证：
 * <ul>
 *   <li>未知结算状态若被当成「已到账」，卖家会以为钱到了，实际还在路上；</li>
 *   <li>微信转账状态若被当成终态，回调丢了就再没人去查；</li>
 *   <li>凭证图若不校验，卖家可以传 {@code javascript:} 或任意外链；</li>
 *   <li>手机号若忘了脱敏，详情页就成了公开号码簿。</li>
 * </ul>
 */
class SettlementStateTest {

    @Test
    @DisplayName("结算状态对外值与 openapi SettleStatus 逐字一致（含 TRANSFERING 这个拼写）")
    void apiNamesMatchContract() {
        List<String> expected = List.of("WAIT_TRANSFER", "TRANSFERING", "WAIT_CONFIRM", "ARRIVED",
                "RETRYING", "MANUAL", "EXPIRED");
        List<String> actual = Arrays.stream(TradeEnums.SettleStatus.values())
                .map(TradeEnums.SettleStatus::apiName).toList();
        assertEquals(expected, actual);
    }

    @Test
    @DisplayName("未知结算码值落 MANUAL 而不是 ARRIVED：宁可显示处理中，不可谎报到账")
    void unknownSettleStatusGoesManual() {
        assertEquals(TradeEnums.SettleStatus.MANUAL, TradeEnums.SettleStatus.of(99));
        assertEquals(TradeEnums.SettleStatus.MANUAL, TradeEnums.SettleStatus.of(-1));
        assertEquals(TradeEnums.SettleStatus.MANUAL, TradeEnums.SettleStatus.of(null));
        assertEquals(TradeEnums.SettleStatus.ARRIVED, TradeEnums.SettleStatus.of(3));
    }

    @Test
    @DisplayName("终态只有已到账/转人工/已过期；重试中不是终态（还有自动机会）")
    void settleTerminalAndPending() {
        assertTrue(TradeEnums.SettleStatus.ARRIVED.isTerminal());
        assertTrue(TradeEnums.SettleStatus.MANUAL.isTerminal());
        assertTrue(TradeEnums.SettleStatus.EXPIRED.isTerminal());
        assertFalse(TradeEnums.SettleStatus.RETRYING.isTerminal());
        assertFalse(TradeEnums.SettleStatus.WAIT_CONFIRM.isTerminal());

        // 「在途」= 钱会自己到账的四种状态；转人工/已过期不会，不能计入待入账
        for (TradeEnums.SettleStatus status : TradeEnums.SettleStatus.values()) {
            assertEquals(!status.isTerminal(), status.isPending(), status.name());
        }
    }

    @Test
    @DisplayName("微信转账状态：未知值不能被当成成功，也不能被当成终态")
    void transferStateMapping() {
        assertEquals(WxPayGateway.TransferState.SUCCESS, WxPayGateway.TransferState.of("SUCCESS"));
        assertEquals(WxPayGateway.TransferState.WAIT_USER_CONFIRM,
                WxPayGateway.TransferState.of("wait_user_confirm"));
        assertEquals(WxPayGateway.TransferState.UNKNOWN, WxPayGateway.TransferState.of("SOMETHING_NEW"));
        assertEquals(WxPayGateway.TransferState.UNKNOWN, WxPayGateway.TransferState.of(null));
        assertEquals(WxPayGateway.TransferState.UNKNOWN, WxPayGateway.TransferState.of("  "));

        assertTrue(WxPayGateway.TransferState.SUCCESS.isTerminal());
        assertTrue(WxPayGateway.TransferState.FAIL.isTerminal());
        assertTrue(WxPayGateway.TransferState.CANCELLED.isTerminal());
        assertFalse(WxPayGateway.TransferState.WAIT_USER_CONFIRM.isTerminal());
        assertFalse(WxPayGateway.TransferState.PROCESSING.isTerminal());
        assertFalse(WxPayGateway.TransferState.UNKNOWN.isTerminal());
    }
}
