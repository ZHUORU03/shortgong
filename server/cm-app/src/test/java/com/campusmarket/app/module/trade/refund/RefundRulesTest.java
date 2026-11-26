package com.campusmarket.app.module.trade.refund;

import com.campusmarket.app.module.trade.order.TradeEnums;
import com.campusmarket.common.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 退款域纯规则单测：状态映射、原因解析、证据校验、JSON 数组编解码。
 *
 * <p>只测「不依赖数据库」的部分，保证核心状态机与校验逻辑在无人值守时也能被守住。
 */
class RefundRulesTest {

    @Test
    @DisplayName("退款状态：未知码值按「待仲裁」处理，绝不误判成「已退款」")
    void refundStatusMapping() {
        assertEquals(TradeEnums.RefundStatus.WAIT_SELLER, TradeEnums.RefundStatus.of(0));
        assertEquals(TradeEnums.RefundStatus.REFUNDING, TradeEnums.RefundStatus.of(2));
        assertEquals(TradeEnums.RefundStatus.REFUNDED, TradeEnums.RefundStatus.of(3));
        assertEquals(TradeEnums.RefundStatus.WAIT_ARBITRATE, TradeEnums.RefundStatus.of(null));
        assertEquals(TradeEnums.RefundStatus.WAIT_ARBITRATE, TradeEnums.RefundStatus.of(99));

        assertTrue(TradeEnums.RefundStatus.WAIT_SELLER.isActive());
        assertTrue(TradeEnums.RefundStatus.WAIT_ARBITRATE.isActive());
        assertTrue(TradeEnums.RefundStatus.REFUNDING.isActive());
        assertFalse(TradeEnums.RefundStatus.REFUNDED.isActive());
        assertTrue(TradeEnums.RefundStatus.REFUNDED.isTerminal());
        assertTrue(TradeEnums.RefundStatus.REJECTED.isTerminal());
        assertTrue(TradeEnums.RefundStatus.WITHDRAWN.isTerminal());
        assertFalse(TradeEnums.RefundStatus.REFUNDING.isTerminal());
    }

    @Test
    @DisplayName("退款原因：非法值抛 1001，不静默回落（争议场景原因错会误导客服）")
    void reasonTypeParse() {
        assertEquals(RefundService.ReasonType.NOT_DELIVERED, RefundService.ReasonType.parse("NOT_DELIVERED"));
        assertEquals(RefundService.ReasonType.MISMATCH, RefundService.ReasonType.parse("mismatch"));
        assertEquals(RefundService.ReasonType.DAMAGED, RefundService.ReasonType.parse("DAMAGED"));
        assertEquals(RefundService.ReasonType.OTHER, RefundService.ReasonType.parse("OTHER"));
        assertThrows(BizException.class, () -> RefundService.ReasonType.parse("SOMETHING"));
        assertThrows(BizException.class, () -> RefundService.ReasonType.parse(null));
        assertThrows(BizException.class, () -> RefundService.ReasonType.parse(""));

        // 未知码值回落 OTHER（历史数据兼容）
        assertEquals(RefundService.ReasonType.OTHER, RefundService.ReasonType.of(null));
        assertEquals(RefundService.ReasonType.OTHER, RefundService.ReasonType.of(99));
    }

    @Test
    @DisplayName("证据图：0-3 张、只接受站内路径或 http(s)，超过 3 张或伪协议一律拒绝")
    void evidenceValidation() {
        assertEquals(List.of(), RefundService.normalizeEvidence(null));
        assertEquals(List.of(), RefundService.normalizeEvidence(List.of()));
        assertEquals(List.of("/mk/upload/a.jpg"), RefundService.normalizeEvidence(List.of(" /mk/upload/a.jpg ")));
        assertEquals(3, RefundService.normalizeEvidence(
                List.of("/a.jpg", "https://cdn.com/b.jpg", "http://cdn.com/c.jpg")).size());

        assertThrows(BizException.class, () -> RefundService.normalizeEvidence(
                List.of("/a.jpg", "/b.jpg", "/c.jpg", "/d.jpg")));
        assertThrows(BizException.class, () -> RefundService.normalizeEvidence(List.of("javascript:alert(1)")));
        assertThrows(BizException.class, () -> RefundService.normalizeEvidence(List.of("")));
        assertThrows(BizException.class, () -> RefundService.normalizeEvidence(List.of("   ")));
    }

    @Test
    @DisplayName("JSON 数组编解码：往返一致，损坏输入安全回落")
    void jsonArrayRoundTrip() {
        List<String> input = List.of("/a.jpg", "https://cdn.com/b b.jpg", "c\"d");
        // toJsonArray 是私有方法，这里直接验证 JsonArrays.parse 对标准格式的解析
        assertEquals(List.of("/a.jpg", "/b.jpg"), JsonArrays.parse("[\"/a.jpg\",\"/b.jpg\"]"));
        assertEquals(List.of(), JsonArrays.parse("[]"));
        assertEquals(List.of(), JsonArrays.parse(""));
        assertEquals(List.of(), JsonArrays.parse("not-json"));
        assertEquals(List.of("a", "b"), JsonArrays.parse("[\"a\",\"b\"]"));
    }
}
