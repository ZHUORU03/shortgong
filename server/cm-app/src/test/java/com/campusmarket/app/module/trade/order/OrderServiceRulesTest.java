package com.campusmarket.app.module.trade.order;

import com.campusmarket.common.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 订单域两条「纯函数」规则的回归测试：凭证图校验与手机号脱敏。
 *
 * <p>之所以单独抽出来测，是因为它们**不依赖数据库也不需要 Spring**：
 * 而它们的失效方式恰恰是最难在联调里发现的——
 * 凭证图少校验一次，卖家就能把任意外链塞进买家的凭证九宫格；
 * 手机号忘了脱敏，详情页就变成了一个对全部参与者开放的号码簿。
 */
class OrderServiceRulesTest {

    @Test
    @DisplayName("凭证图：1-3 张、只接受站内路径或 http(s)，空数组与伪协议一律 3007")
    void proofImagesValidation() {
        assertEquals(List.of("/mk/upload/2026/10/25/p1.jpg"),
                OrderService.normalizeProofImages(List.of(" /mk/upload/2026/10/25/p1.jpg ")));
        assertEquals(3, OrderService.normalizeProofImages(List.of(
                "/mk/upload/a.jpg", "https://cdn.example.com/b.jpg", "http://cdn.example.com/c.jpg")).size());

        assertThrows(BizException.class, () -> OrderService.normalizeProofImages(null));
        assertThrows(BizException.class, () -> OrderService.normalizeProofImages(List.of()));
        assertThrows(BizException.class, () -> OrderService.normalizeProofImages(
                List.of("/a.jpg", "/b.jpg", "/c.jpg", "/d.jpg")));
        assertThrows(BizException.class, () -> OrderService.normalizeProofImages(List.of("javascript:alert(1)")));
        assertThrows(BizException.class, () -> OrderService.normalizeProofImages(List.of("")));
        assertThrows(BizException.class, () -> OrderService.normalizeProofImages(List.of("   ")));
        assertThrows(BizException.class, () -> OrderService.normalizeProofImages(
                List.of("/" + "a".repeat(300))));
    }

    @Test
    @DisplayName("详情页手机号必须脱敏：完整号码只能走留痕接口")
    void phoneIsMasked() {
        assertEquals("138****8000", OrderService.maskPhone("13800138000"));
        assertEquals("123****4567", OrderService.maskPhone("1234567"));
        assertNull(OrderService.maskPhone(null));
        // 太短的值原样返回：宁可显示，也不要因为脱敏逻辑炸异常打断详情页
        assertEquals("1234", OrderService.maskPhone("1234"));
    }
}
