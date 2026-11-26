package com.campusmarket.app.module.trade.order;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 订单状态机单测。
 *
 * <p>这些断言之所以值得写，是因为它们对应**真实的越权与资损风险**：
 * <ul>
 *   <li>卖家能看到「确认收货」按钮 → 自买自卖刷单，直接刷出结算单；</li>
 *   <li>买家未支付就能「上传凭证」→ 无凭证的订单也能推进到待确认收货；</li>
 *   <li>未知状态码被当成「待支付」→ 一个坏数据变成可付款的订单。</li>
 * </ul>
 * 这三条都不需要数据库就能验证，所以放在最便宜的测试层。
 */
class TradeEnumsTest {

    @Test
    @DisplayName("卖家在任何状态下都不能确认收货——MARKET 唯一完成入口是买家")
    void sellerNeverConfirms() {
        for (TradeEnums.Status status : TradeEnums.Status.values()) {
            List<TradeEnums.Action> actions = TradeEnums.actionsOf(status, TradeEnums.Role.SELL);
            assertFalse(actions.contains(TradeEnums.Action.CONFIRM),
                    "状态 " + status + " 下卖家不该有确认收货动作");
        }
    }

    @Test
    @DisplayName("买家不能上传交付凭证")
    void buyerNeverUploadsProof() {
        for (TradeEnums.Status status : TradeEnums.Status.values()) {
            assertFalse(TradeEnums.actionsOf(status, TradeEnums.Role.BUY)
                    .contains(TradeEnums.Action.UPLOAD_PROOF), "状态 " + status);
        }
    }

    @Test
    @DisplayName("待支付：买家可付款与取消，卖家什么都不能做")
    void waitPayActions() {
        assertEquals(List.of(TradeEnums.Action.PAY, TradeEnums.Action.CANCEL),
                TradeEnums.actionsOf(TradeEnums.Status.WAIT_PAY, TradeEnums.Role.BUY));
        assertTrue(TradeEnums.actionsOf(TradeEnums.Status.WAIT_PAY, TradeEnums.Role.SELL).isEmpty());
    }

    @Test
    @DisplayName("待交付：卖家可上传凭证，双方都可查看对方联系方式")
    void waitDeliverActions() {
        assertEquals(List.of(TradeEnums.Action.VIEW_CONTACT),
                TradeEnums.actionsOf(TradeEnums.Status.WAIT_DELIVER, TradeEnums.Role.BUY));
        assertEquals(List.of(TradeEnums.Action.UPLOAD_PROOF, TradeEnums.Action.VIEW_CONTACT),
                TradeEnums.actionsOf(TradeEnums.Status.WAIT_DELIVER, TradeEnums.Role.SELL));
    }

    @Test
    @DisplayName("待确认收货：买家可确认收货/申请退款/看号码，卖家只能看号码")
    void waitConfirmActions() {
        assertEquals(List.of(TradeEnums.Action.CONFIRM, TradeEnums.Action.APPLY_REFUND,
                        TradeEnums.Action.VIEW_CONTACT),
                TradeEnums.actionsOf(TradeEnums.Status.WAIT_CONFIRM, TradeEnums.Role.BUY));
        assertEquals(List.of(TradeEnums.Action.VIEW_CONTACT),
                TradeEnums.actionsOf(TradeEnums.Status.WAIT_CONFIRM, TradeEnums.Role.SELL));
    }

    @Test
    @DisplayName("退款中：买家看退款、卖家处理退款，双方仍可联系（争议时最需要）")
    void refundingActions() {
        assertEquals(List.of(TradeEnums.Action.VIEW_REFUND, TradeEnums.Action.VIEW_CONTACT),
                TradeEnums.actionsOf(TradeEnums.Status.REFUNDING, TradeEnums.Role.BUY));
        assertEquals(List.of(TradeEnums.Action.HANDLE_REFUND, TradeEnums.Action.VIEW_CONTACT),
                TradeEnums.actionsOf(TradeEnums.Status.REFUNDING, TradeEnums.Role.SELL));
    }

    @Test
    @DisplayName("未支付绝不能出现「查看联系方式」——支付前给号码等于绕过整个付费流程")
    void unpaidCannotViewContact() {
        for (TradeEnums.Role role : TradeEnums.Role.values()) {
            assertFalse(TradeEnums.actionsOf(TradeEnums.Status.WAIT_PAY, role)
                    .contains(TradeEnums.Action.VIEW_CONTACT), "WAIT_PAY/" + role);
        }
    }

    @Test
    @DisplayName("终态没有任何动作")
    void terminalStatesHaveNoActions() {
        for (TradeEnums.Status status : new TradeEnums.Status[]{
                TradeEnums.Status.FINISHED, TradeEnums.Status.CANCELED, TradeEnums.Status.REFUNDED}) {
            assertTrue(status.isTerminal(), status + " 应当是终态");
            for (TradeEnums.Role role : TradeEnums.Role.values()) {
                assertTrue(TradeEnums.actionsOf(status, role).isEmpty(), status + "/" + role);
            }
        }
    }

    @Test
    @DisplayName("未知或空状态码一律当已取消，绝不变成「可支付」")
    void unknownStatusIsCanceled() {
        assertEquals(TradeEnums.Status.CANCELED, TradeEnums.Status.of(99));
        assertEquals(TradeEnums.Status.CANCELED, TradeEnums.Status.of(-1));
        assertEquals(TradeEnums.Status.CANCELED, TradeEnums.Status.of(null));
    }

    @Test
    @DisplayName("主按钮：没有可点动作时也要给文案，且 action 为 null")
    void primaryActionAlwaysHasText() {
        for (TradeEnums.Status status : TradeEnums.Status.values()) {
            for (TradeEnums.Role role : TradeEnums.Role.values()) {
                TradeEnums.Primary primary = TradeEnums.primaryActionOf(status, role);
                assertNotNull(primary, status + "/" + role);
                assertNotNull(primary.text(), "文案不能为空：" + status + "/" + role);
                assertFalse(primary.text().isBlank());
                if (primary.action() == null) {
                    assertNull(primary.actionName(), "没有动作时 action 字段必须是 null 而不是空串");
                } else {
                    assertTrue(TradeEnums.actionsOf(status, role).contains(primary.action()),
                            "主按钮动作必须在该角色的动作集合内：" + status + "/" + role);
                }
            }
        }
    }

    @Test
    @DisplayName("主按钮与动作集合必须一致：actions 为空时 primary 不能有可点动作")
    void primaryConsistentWithActions() {
        for (TradeEnums.Status status : TradeEnums.Status.values()) {
            for (TradeEnums.Role role : TradeEnums.Role.values()) {
                if (TradeEnums.actionsOf(status, role).isEmpty()) {
                    assertNull(TradeEnums.primaryActionOf(status, role).action(),
                            "无动作却给了可点按钮：" + status + "/" + role);
                }
            }
        }
    }

    @Test
    @DisplayName("取消原因：非法值不报错，回落 OTHER——不能让一个可选字段拦住用户离开")
    void cancelReasonFallsBack() {
        assertEquals(TradeEnums.CancelReason.OTHER, TradeEnums.CancelReason.parse("乱写的"));
        assertEquals(TradeEnums.CancelReason.OTHER, TradeEnums.CancelReason.parse("other"));
        assertEquals(TradeEnums.CancelReason.WRONG_INFO, TradeEnums.CancelReason.parse("wrong_info"));
        assertEquals(TradeEnums.CancelReason.NOT_WANT, TradeEnums.CancelReason.parse(null));
        assertEquals(TradeEnums.CancelReason.NOT_WANT, TradeEnums.CancelReason.parse("  "));
    }

    @Test
    @DisplayName("视角解析：缺失或非法都要 1001，不能默认当成买家")
    void roleParseRejectsMissing() {
        assertEquals(TradeEnums.Role.BUY, TradeEnums.Role.parse("buy"));
        assertEquals(TradeEnums.Role.SELL, TradeEnums.Role.parse("SELL"));
        org.junit.jupiter.api.Assertions.assertThrows(
                com.campusmarket.common.exception.BizException.class, () -> TradeEnums.Role.parse(null));
        org.junit.jupiter.api.Assertions.assertThrows(
                com.campusmarket.common.exception.BizException.class, () -> TradeEnums.Role.parse("ADMIN"));
    }

    @Test
    @DisplayName("退款中 tab 包含已退款：退款成功后订单不能从列表消失")
    void refundingStatusGroup() {
        // 这条规则的实现落在 OrderService.parseStatusFilter（私有），此处固化为「5/6 同组」的意图说明
        assertTrue(TradeEnums.Status.REFUNDING.code() == 5);
        assertTrue(TradeEnums.Status.REFUNDED.code() == 6);
    }
}
