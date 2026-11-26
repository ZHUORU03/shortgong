package com.campusmarket.app.module.wanted;

import com.campusmarket.common.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 求购域纯规则单测：状态映射、动作推导、状态解析。
 */
class WantedEnumsTest {

    @Test
    @DisplayName("求购状态：未知码值按「已过期」处理，绝不把坏数据放回广场")
    void statusMapping() {
        assertEquals(WantedEnums.Status.ACTIVE, WantedEnums.Status.of(0));
        assertEquals(WantedEnums.Status.RESOLVED, WantedEnums.Status.of(1));
        assertEquals(WantedEnums.Status.EXPIRED, WantedEnums.Status.of(2));
        assertEquals(WantedEnums.Status.CLOSED, WantedEnums.Status.of(3));
        assertEquals(WantedEnums.Status.VIOLATED, WantedEnums.Status.of(4));
        assertEquals(WantedEnums.Status.EXPIRED, WantedEnums.Status.of(null));
        assertEquals(WantedEnums.Status.EXPIRED, WantedEnums.Status.of(99));

        assertFalse(WantedEnums.Status.ACTIVE.isTerminal());
        assertTrue(WantedEnums.Status.RESOLVED.isTerminal());
        assertTrue(WantedEnums.Status.EXPIRED.isTerminal());
        assertTrue(WantedEnums.Status.CLOSED.isTerminal());
    }

    @Test
    @DisplayName("动作推导：只有「有效」态有动作，且区分本人/他人")
    void actionsOf() {
        // 本人有效：解决 + 关闭
        assertEquals(List.of(WantedEnums.Action.RESOLVE, WantedEnums.Action.CLOSE),
                WantedEnums.actionsOf(WantedEnums.Status.ACTIVE, true));
        // 他人有效：联系
        assertEquals(List.of(WantedEnums.Action.CONTACT),
                WantedEnums.actionsOf(WantedEnums.Status.ACTIVE, false));
        // 本人已解决：可重新发布
        assertEquals(List.of(WantedEnums.Action.REPUBLISH),
                WantedEnums.actionsOf(WantedEnums.Status.RESOLVED, true));
        // 他人已解决：无动作
        assertEquals(List.of(), WantedEnums.actionsOf(WantedEnums.Status.RESOLVED, false));
        // 已过期/已关闭/违规：一律无动作（违规重新发布在 Service 层再拦一次）
        assertEquals(List.of(), WantedEnums.actionsOf(WantedEnums.Status.EXPIRED, true));
        assertEquals(List.of(), WantedEnums.actionsOf(WantedEnums.Status.CLOSED, true));
        assertEquals(List.of(), WantedEnums.actionsOf(WantedEnums.Status.VIOLATED, true));
    }

    @Test
    @DisplayName("状态过滤解析：非法值抛 1001，不静默忽略（静默会让用户以为筛选没生效）")
    void parseStatus() {
        assertEquals(WantedEnums.Status.ACTIVE, WantedEnums.parseStatus("ACTIVE"));
        assertEquals(WantedEnums.Status.RESOLVED, WantedEnums.parseStatus("resolved"));
        assertThrows(BizException.class, () -> WantedEnums.parseStatus("SOMETHING"));
    }
}
