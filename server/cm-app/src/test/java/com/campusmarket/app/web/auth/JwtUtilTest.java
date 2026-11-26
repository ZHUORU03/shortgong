package com.campusmarket.app.web.auth;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JWT 签发与校验。
 *
 * <p>重点不是「能签能解」，而是<b>各种坏 token 都必须被拒且被折叠成 1002</b>——
 * 一旦某类非法 token 能通过，等于任何人都能伪造身份。
 */
@DisplayName("JWT 签发与校验")
class JwtUtilTest {

    /** 生产用 openssl rand -base64 48，这里用等价的 48 字节明文 */
    private static final String SECRET = "campus-market-unit-test-secret-0123456789abcdef";

    private final JwtUtil jwtUtil = new JwtUtil(SECRET, 7);

    @Test
    @DisplayName("签发后能解回同样的 uid 与 schoolId")
    void roundTrip() {
        String token = jwtUtil.issue(10023L, 3);

        AuthPrincipal principal = jwtUtil.parse(token);

        assertEquals(10023L, principal.uid());
        assertEquals(3, principal.schoolId());
        assertTrue(principal.hasSchool());
        assertNotNull(principal.jti(), "jti 必须有值，退出登录要靠它写黑名单");
        assertTrue(principal.remainingSeconds() > 6 * 24 * 3600, "7 天有效期，剩余应大于 6 天");
    }

    @Test
    @DisplayName("未选校：schoolId 为 null，token 依然合法")
    void noSchool() {
        String token = jwtUtil.issue(1L, null);

        AuthPrincipal principal = jwtUtil.parse(token);

        assertNull(principal.schoolId(), "未选校不该被塞成 0 或空串");
        assertFalse(principal.hasSchool());
    }

    @Test
    @DisplayName("expiresIn 与契约一致：7 天 = 604800 秒")
    void ttlMatchesContract() {
        assertEquals(604800L, jwtUtil.ttlSeconds());
    }

    @Test
    @DisplayName("换密钥签的 token 一律拒绝")
    void rejectsForeignSignature() {
        JwtUtil attacker = new JwtUtil("another-secret-key-0123456789abcdefghijk", 7);
        String forged = attacker.issue(999L, 1);

        BizException e = assertThrows(BizException.class, () -> jwtUtil.parse(forged));
        assertEquals(ErrorCode.UNAUTHORIZED, e.getErrorCode());
    }

    @Test
    @DisplayName("改了一个字符的 token 一律拒绝")
    void rejectsTamperedToken() {
        String token = jwtUtil.issue(10023L, 3);
        // 翻转最后一位：base64url 最后一字节可能在填充位，用倒数第 5 位更稳
        int pos = token.length() - 5;
        char flipped = token.charAt(pos) == 'A' ? 'B' : 'A';
        String tampered = token.substring(0, pos) + flipped + token.substring(pos + 1);

        BizException e = assertThrows(BizException.class, () -> jwtUtil.parse(tampered));
        assertEquals(ErrorCode.UNAUTHORIZED, e.getErrorCode());
    }

    @Test
    @DisplayName("过期 token 拒绝，不能因为签名合法就放行")
    void rejectsExpired() {
        String expired = Jwts.builder()
                .id("expired-jti")
                .claim("uid", 10023L)
                .issuedAt(Date.from(Instant.now().minusSeconds(7200)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        BizException e = assertThrows(BizException.class, () -> jwtUtil.parse(expired));
        assertEquals(ErrorCode.UNAUTHORIZED, e.getErrorCode());
    }

    @Test
    @DisplayName("乱七八糟的字符串拒绝")
    void rejectsGarbage() {
        assertThrows(BizException.class, () -> jwtUtil.parse("not-a-token"));
        assertThrows(BizException.class, () -> jwtUtil.parse("a.b.c"));
        assertThrows(BizException.class, () -> jwtUtil.parse(""));
    }

    @Test
    @DisplayName("密钥过短或为空时启动即失败，不要等到上线才 500")
    void rejectsWeakSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtUtil("short", 7));
        assertThrows(IllegalStateException.class, () -> new JwtUtil("", 7));
        assertThrows(IllegalStateException.class, () -> new JwtUtil(null, 7));
    }
}
