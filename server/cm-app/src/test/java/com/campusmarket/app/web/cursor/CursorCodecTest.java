package com.campusmarket.app.web.cursor;

import com.campusmarket.common.exception.BizException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 游标编解码。
 *
 * <p>核心风险是<b>客户端伪造游标</b>：游标里的值直接进 SQL 的 WHERE 条件，
 * 不签名就等于把内部字段名和排序语义交给客户端随手改。这里逐条钉死「改了就必须拒」。
 */
@DisplayName("游标编解码")
class CursorCodecTest {

    private static final String SECRET = "campus-market-unit-test-secret-0123456789abcdef";

    private final CursorCodec codec = new CursorCodec(SECRET, new ObjectMapper());

    private static Map<String, String> sample() {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("t", "2026-10-25 18:20:00");
        payload.put("id", "1024");
        return payload;
    }

    @Test
    @DisplayName("编码后能解回原值")
    void roundTrip() {
        Map<String, String> decoded = codec.decode(codec.encode(sample()));

        assertEquals("2026-10-25 18:20:00", decoded.get("t"));
        assertEquals("1024", decoded.get("id"));
    }

    @Test
    @DisplayName("同一个 payload 两次编码的签名相同（确定性，便于断言与排查）")
    void deterministic() {
        assertEquals(codec.encode(sample()), codec.encode(sample()));
    }

    @Test
    @DisplayName("改了 body 里的内容就拒")
    void rejectsTamperedBody() {
        String cursor = codec.encode(sample());
        String mac = cursor.substring(cursor.indexOf('.') + 1);
        String forgedBody = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"t\":\"1999-01-01 00:00:00\",\"id\":\"1\"}".getBytes());

        assertThrows(BizException.class, () -> codec.decode(forgedBody + "." + mac));
    }

    @Test
    @DisplayName("改了签名就拒")
    void rejectsTamperedMac() {
        String cursor = codec.encode(sample());
        String body = cursor.substring(0, cursor.indexOf('.'));

        assertThrows(BizException.class, () -> codec.decode(body + ".AAAAAAAAAAAAAAAAAAAAAA"));
    }

    @Test
    @DisplayName("别的密钥签的游标拒掉（防止用测试环境游标打生产）")
    void rejectsForeignSecret() {
        CursorCodec other = new CursorCodec("another-secret-key-0123456789abcdefghijk", new ObjectMapper());

        assertThrows(BizException.class, () -> codec.decode(other.encode(sample())));
    }

    @Test
    @DisplayName("空游标视为第一页，不报错")
    void emptyCursorMeansFirstPage() {
        assertTrue(codec.decode(null).isEmpty());
        assertTrue(codec.decode("").isEmpty());
        assertTrue(codec.decode("   ").isEmpty());
    }

    @Test
    @DisplayName("格式残缺的游标拒掉")
    void rejectsMalformed() {
        assertThrows(BizException.class, () -> codec.decode("nodothere"));
        assertThrows(BizException.class, () -> codec.decode("body."));
        assertThrows(BizException.class, () -> codec.decode(".mac"));
    }

    @Test
    @DisplayName("游标不能太长：body 本身是紧凑 JSON，超长说明有人在塞东西")
    void cursorIsCompact() {
        String cursor = codec.encode(sample());
        assertTrue(cursor.length() < 160, "实测约 100 字符，超过 160 说明格式退化了");
        assertNotEquals(cursor, codec.encode(Map.of("t", "x", "id", "1")));
    }
}
