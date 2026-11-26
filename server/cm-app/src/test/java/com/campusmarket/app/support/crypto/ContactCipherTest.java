package com.campusmarket.app.support.crypto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 联系方式加密。
 *
 * <p>这些用例在防的是「加密看起来正常、实际上可被篡改或可被复用 IV」这类问题：
 * 它们不会让功能报错，只会在某天被拿去做密文分析时才暴露。
 */
class ContactCipherTest {

    private static final String JWT_SECRET = "test-jwt-secret-must-be-long-enough-0123456789";

    private final ContactCipher cipher = new ContactCipher("", JWT_SECRET);

    @Test
    @DisplayName("加解密往返：手机号能原样取回")
    void roundTrip() {
        byte[] stored = cipher.encrypt("13800138000");
        assertEquals("13800138000", cipher.decrypt(stored));
    }

    @Test
    @DisplayName("同一明文两次加密结果不同（IV 随机）")
    void ivIsRandom() {
        byte[] a = cipher.encrypt("13800138000");
        byte[] b = cipher.encrypt("13800138000");
        assertNotEquals(new String(a, StandardCharsets.ISO_8859_1),
                new String(b, StandardCharsets.ISO_8859_1));
        // 但都能解回同一个值
        assertEquals(cipher.decrypt(a), cipher.decrypt(b));
    }

    @Test
    @DisplayName("密文被改一个字节就解不开，而不是解出乱码当手机号返回")
    void tamperedCipherIsRejected() {
        byte[] stored = cipher.encrypt("13800138000");
        // 改最后一个字节（GCM tag 区域），必然验签失败
        stored[stored.length - 1] ^= 0x01;
        assertThrows(IllegalStateException.class, () -> cipher.decrypt(stored));
    }

    @Test
    @DisplayName("空值不加密，返回 null（列允许 NULL，不能塞空数组占位）")
    void encryptsNullToNull() {
        assertNull(cipher.encrypt(null));
        assertNull(cipher.encrypt(""));
        assertNull(cipher.encrypt("   "));
        assertNull(cipher.decrypt(null));
        assertNull(cipher.decrypt(new byte[0]));
    }

    @Test
    @DisplayName("长度不足以容纳 IV 的密文直接返回 null，不抛异常")
    void tooShortCipherReturnsNull() {
        assertNull(cipher.decrypt(new byte[11]));
    }

    @Test
    @DisplayName("后 4 位提取：正常、过短、null")
    void tailOf() {
        assertEquals("8000", ContactCipher.tailOf("13800138000"));
        assertEquals("8000", ContactCipher.tailOf(" 13800138000 "));
        assertNull(ContactCipher.tailOf("123"));
        assertNull(ContactCipher.tailOf(null));
    }

    @Test
    @DisplayName("显式配置 32 字节 base64 密钥可用")
    void acceptsBase64Key() {
        String base64 = Base64.getEncoder().encodeToString(
                "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
        ContactCipher other = new ContactCipher(base64, JWT_SECRET);
        assertEquals("13900139000", other.decrypt(other.encrypt("13900139000")));
    }

    @Test
    @DisplayName("密钥长度不合规时报错，而不是静默降级成弱密钥")
    void rejectsBadKeyLength() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new ContactCipher("too-short", JWT_SECRET));
        assertTrue(e.getMessage().contains("32"));
    }
}
