package com.campusmarket.app.web.auth;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 签发与校验（HS256）。
 *
 * <p>契约（接口说明书 §1.3）：
 * <pre>Payload = { "uid": 10023, "schoolId": 3, "scope": "user", "jti": "...", "exp": ... }</pre>
 * <b>不放 openid、不放手机号</b>——token 会存在小程序本地、会上报到第三方统计，放 PII 等于泄露。
 *
 * <p>三个刻意的设计：
 * <ul>
 *   <li><b>不做 refresh token</b>：过期即静默 {@code wx.login} 重签，用户无感。多一套 refresh
 *       流程就多一套失效边界，收益为零。</li>
 *   <li><b>schoolId 写进 payload</b>：切校必须换 token，服务端不需要每次请求查库确认学校。</li>
 *   <li><b>密钥长度硬校验</b>：HS256 要求 ≥256 bit，配个 8 位密码会直接抛
 *       {@code WeakKeyException}，在这里提前失败比上线后 500 好。</li>
 * </ul>
 */
@Component
public class JwtUtil {

    private static final Logger log = LoggerFactory.getLogger(JwtUtil.class);

    private static final String CLAIM_UID = "uid";
    private static final String CLAIM_SCHOOL_ID = "schoolId";
    private static final String CLAIM_SCOPE = "scope";
    public static final String SCOPE_USER = "user";
    public static final String SCOPE_ADMIN = "admin";

    private final SecretKey key;
    private final long ttlSeconds;

    public JwtUtil(@Value("${cm.jwt.secret}") String secret,
                   @Value("${cm.jwt.ttl-days:7}") int ttlDays) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("cm.jwt.secret 未配置（环境变量 MK_JWT_SECRET），服务拒绝启动");
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException(
                    "cm.jwt.secret 长度 " + bytes.length + " 字节，HS256 要求至少 32 字节；"
                            + "用 openssl rand -base64 48 重新生成");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.ttlSeconds = Math.max(1, ttlDays) * 86_400L;
    }

    /** token 有效期（秒），登录响应里的 {@code expiresIn} */
    public long ttlSeconds() {
        return ttlSeconds;
    }

    /**
     * 签发。{@code schoolId} 允许为 null（未选校）。
     *
     * @param schoolId 当前学校；切校时用新值重签
     */
    public String issue(long uid, Integer schoolId) {
        return issue(uid, schoolId, SCOPE_USER);
    }

    /**
     * 签发（指定 scope）。管理端 token 用 {@link #SCOPE_ADMIN}，与用户 token 完全隔离——
     * 用户 token 打管理接口、管理 token 打用户接口都在拦截器层被拒（防止横向越权）。
     */
    public String issue(long uid, Integer schoolId, String scope) {
        Date now = new Date();
        Date exp = new Date(now.getTime() + ttlSeconds * 1000L);
        JwtBuilder builder = Jwts.builder()
                .id(UUID.randomUUID().toString().replace("-", ""))
                .claim(CLAIM_UID, uid)
                .claim(CLAIM_SCOPE, scope == null || scope.isBlank() ? SCOPE_USER : scope)
                .issuedAt(now)
                .expiration(exp);
        // jjwt 的 claim(name, null) 会抛 IllegalArgumentException，未选校干脆不写这个键，
        // 解析侧 get 到 null 即「未选校」
        if (schoolId != null) {
            builder.claim(CLAIM_SCHOOL_ID, schoolId);
        }
        return builder.signWith(key).compact();
    }

    /**
     * 校验并解析。
     *
     * <p>任何失败（过期、签名不符、格式错乱、被改过）统一折叠成 {@code 1002 UNAUTHORIZED}
     * + HTTP 401。**不给前端区分原因**——「签名无效」这类信息对用户没意义，对攻击者却是提示。
     */
    public AuthPrincipal parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            // 注意：不能写 claims.get("uid", Long.class)。jjwt-jackson 把小整数反序列化成
            // Integer，按 Long 取会抛 RequiredTypeException，表现为「登录状态随机失效」。
            Object uidRaw = claims.get(CLAIM_UID);
            if (!(uidRaw instanceof Number number)) {
                throw new BizException(ErrorCode.UNAUTHORIZED);
            }
            Object schoolRaw = claims.get(CLAIM_SCHOOL_ID);
            Integer schoolId = schoolRaw instanceof Number n ? n.intValue() : null;

            long expEpochSecond = claims.getExpiration() == null
                    ? 0L : claims.getExpiration().toInstant().getEpochSecond();

            Object scopeRaw = claims.get(CLAIM_SCOPE);
            String scope = scopeRaw instanceof String s && !s.isBlank() ? s : SCOPE_USER;

            return new AuthPrincipal(number.longValue(), schoolId, claims.getId(), expEpochSecond, scope);
        } catch (ExpiredJwtException e) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("token 解析失败：{}", e.getMessage());
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
    }
}
