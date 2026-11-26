package com.campusmarket.app.support.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 按用户按天的配额计数（接口说明书 §1.8）。
 *
 * <p>键 {@code mk:{uid}:{scene}:{yyyyMMdd}}，TTL 到<b>次日 00:05</b>而不是固定 24 小时：
 * 固定 24h 会让配额在一天中的任意时刻滚动释放，用户上午用完了、下午又能用，
 * 与页面文案「今日剩余 N 次」不符。多留 5 分钟是给跨零点请求的容错。
 *
 * <p><b>Redis 挂了要放行</b>（架构 §10.2）：限流是防滥用，不是交易正确性的一部分。
 * 缓存故障时把所有发布请求挡住，等于用「防刷」把正常用户也封了。降级放行 + ERROR 日志，
 * 让运维从日志发现问题。
 *
 * <p>自增与设过期在**一个 Lua 脚本**里完成。用两步（先 INCR 再 EXPIRE）的话，
 * 中间进程被杀就会留下一个永不过期的键，这个用户的配额从此永远用不完。
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    /** 场景名。**不要用调用方随意传字符串**，散落的字面量会产生互不相干的键，配额被绕过 */
    public static final String SCENE_UPLOAD = "upload";
    public static final String SCENE_PRODUCT_PUBLISH = "product-publish";
    public static final String SCENE_PRODUCT_CONTACT = "product-contact";
    public static final String SCENE_LOGIN = "login";

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private static final RedisScript<Long> INCR_WITH_TTL = new DefaultRedisScript<>("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return n
            """, Long.class);

    private final StringRedisTemplate redis;

    public RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * 占用一次配额。
     *
     * @return {@code true}=放行；{@code false}=超限，调用方回 {@code 1005}
     */
    public boolean tryAcquire(Long uid, String scene, int limit) {
        if (limit <= 0) {
            // 运营把配额配成 0 当作「不限」而不是「全禁」，避免改配置把功能关死
            return true;
        }
        try {
            Long used = redis.execute(INCR_WITH_TTL, List.of(key(uid, scene)), String.valueOf(ttlSeconds()));
            if (used == null) {
                return true;
            }
            if (used > limit) {
                log.info("配额超限 uid={} scene={} used={} limit={}", uid, scene, used, limit);
                return false;
            }
            return true;
        } catch (RuntimeException e) {
            log.error("配额计数失败，本次放行（Redis 不可用）uid={} scene={}", uid, scene, e);
            return true;
        }
    }

    /** 今日已用次数；Redis 异常返回 0（页面显示「剩余满额」比显示「剩余 0」更安全） */
    public int used(Long uid, String scene) {
        try {
            String raw = redis.opsForValue().get(key(uid, scene));
            return raw == null ? 0 : Integer.parseInt(raw);
        } catch (RuntimeException e) {
            log.warn("读取配额失败 uid={} scene={}", uid, scene, e);
            return 0;
        }
    }

    /** 今日剩余次数，用于「今天还能分享 N 次」这类文案 */
    public int remaining(Long uid, String scene, int limit) {
        return Math.max(0, limit - used(uid, scene));
    }

    /** 已用次数 +1 但不校验上限（分享加权这类「超限不报错、只是不再生效」的场景用） */
    public void mark(Long uid, String scene) {
        try {
            redis.execute(INCR_WITH_TTL, List.of(key(uid, scene)), String.valueOf(ttlSeconds()));
        } catch (RuntimeException e) {
            log.warn("配额自增失败（已忽略）uid={} scene={}", uid, scene, e);
        }
    }

    private String key(Long uid, String scene) {
        return "mk:" + uid + ":" + scene + ":" + LocalDateTime.now().format(DAY);
    }

    /** 距次日 00:05 的秒数，最小 1 秒 */
    private long ttlSeconds() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = now.toLocalDate().plusDays(1).atTime(LocalTime.of(0, 5));
        return Math.max(1L, Duration.between(now, expireAt).getSeconds());
    }
}
