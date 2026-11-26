package com.campusmarket.app.web.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 退出登录的 token 黑名单（API-A07）。
 *
 * <p>为什么需要：JWT 是自包含的，服务端不存会话。用户点「退出登录」后如果不做处理，
 * 那串 token 在 7 天内仍然有效——手机被他人拿到就能继续用。黑名单是这个问题的最小代价解法：
 * 只存 {@code jti}，TTL 设为 token 剩余有效期，过期自然淘汰，不会无限增长。
 *
 * <p><b>Redis 不可用时的取舍：放行（fail-open）</b>。黑名单是「吊销已发 token」的增强能力，
 * 不是身份认证本身；如果因为 Redis 抖动就让全站用户登录失效，故障面远大于收益。
 * 失败时打 ERROR 日志，便于事后追溯。
 */
@Component
public class TokenBlacklist {

    private static final Logger log = LoggerFactory.getLogger(TokenBlacklist.class);

    /** 与其它 mk 域键区分；Redis 已选 db3，前缀仍保留便于排查 */
    private static final String KEY_PREFIX = "mk:jwt:blacklist:";

    private final StringRedisTemplate redisTemplate;

    public TokenBlacklist(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /** 拉黑到 token 自然过期为止，不设更长——超出的部分没有意义 */
    public void revoke(AuthPrincipal principal) {
        long ttl = principal.remainingSeconds();
        if (ttl <= 0 || principal.jti() == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(KEY_PREFIX + principal.jti(), "1", Duration.ofSeconds(ttl));
        } catch (RuntimeException e) {
            log.error("写 token 黑名单失败，该 token 将在有效期内继续可用 jti={}", principal.jti(), e);
        }
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(KEY_PREFIX + jti));
        } catch (RuntimeException e) {
            // 见类注释：宁可放过，不可让全站登录失效
            log.error("查 token 黑名单失败，本次按未拉黑处理 jti={}", jti, e);
            return false;
        }
    }
}
