package com.campusmarket.app.module.message;

import com.campusmarket.common.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 消息域纯规则单测：类型映射、type 参数解析。
 */
class MessageEnumsTest {

    @Test
    @DisplayName("消息类型映射：未知码值归「系统」，不隐藏也不误标为交易")
    void typeMapping() {
        assertEquals(MessageEnums.Type.TRADE, MessageEnums.Type.of(1));
        assertEquals(MessageEnums.Type.SYSTEM, MessageEnums.Type.of(2));
        assertEquals(MessageEnums.Type.ALERT, MessageEnums.Type.of(3));
        assertEquals(MessageEnums.Type.SYSTEM, MessageEnums.Type.of(null));
        assertEquals(MessageEnums.Type.SYSTEM, MessageEnums.Type.of(99));

        assertEquals(1, MessageEnums.Type.TRADE.code());
        assertEquals("TRADE", MessageEnums.Type.TRADE.apiName());
        assertEquals("交易", MessageEnums.Type.TRADE.label());
    }

    @Test
    @DisplayName("type 过滤参数：空=全部，大小写不敏感，非法抛 1001")
    void typeParse() {
        assertNull(MessageEnums.parseType(null));
        assertNull(MessageEnums.parseType(""));
        assertNull(MessageEnums.parseType("  "));
        assertEquals(MessageEnums.Type.TRADE, MessageEnums.parseType("TRADE"));
        assertEquals(MessageEnums.Type.ALERT, MessageEnums.parseType("alert"));
        assertEquals(MessageEnums.Type.SYSTEM, MessageEnums.parseType(" System "));

        assertThrows(BizException.class, () -> MessageEnums.parseType("FOO"));
    }
}
