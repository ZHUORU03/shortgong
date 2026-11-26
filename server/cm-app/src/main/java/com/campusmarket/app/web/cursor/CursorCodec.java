package com.campusmarket.app.web.cursor;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 游标分页的编解码（接口说明书 §1.5）。
 *
 * <p>格式：{@code base64url(json).base64url(hmac)}，中间用 {@code .} 分隔。
 *
 * <p><b>为什么签名而不是直接 base64</b>：游标里的 {@code rankTime} 和 {@code id} 是 SQL 的
 * WHERE 条件。不签名的话，用户改一改 base64 就能构造任意条件——虽然只影响自己的查询结果，
 * 但等于把内部字段名与排序语义暴露给客户端（可被用来探测他人商品排序位置）。
 * 签名后客户端只能原样回传，改一个字节就是 1001。
 *
 * <p>签名密钥直接从 JWT 密钥派生（{@code HMAC(secret, "cursor")}），
 * <b>不新增一个环境变量</b>——多一个密钥就多一处配错的机会。
 */
@Component
public class CursorCodec {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final int MAC_BYTES = 16;
    private static final TypeReference<LinkedHashMap<String, String>> MAP_TYPE = new TypeReference<>() {
    };

    private final SecretKeySpec macKey;
    private final ObjectMapper objectMapper;

    public CursorCodec(@Value("${cm.jwt.secret}") String secret, ObjectMapper objectMapper) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("cm.jwt.secret 未配置，游标签名不可用");
        }
        this.macKey = new SecretKeySpec(hkdf(secret), HMAC_ALG);
        this.objectMapper = objectMapper;
    }

    /** 把查询条件编成游标；传入顺序即签名顺序，页面只按 {@code rankTime} + {@code id} 走 */
    public String encode(Map<String, String> payload) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(payload);
            String body = Base64.getUrlEncoder().withoutPadding().encodeToString(json);
            String mac = Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(body));
            return body + "." + mac;
        } catch (Exception e) {
            throw new IllegalStateException("游标编码失败", e);
        }
    }

    /**
     * 解码并验签。任何异常（格式错、签名不符、JSON 坏）都折叠成 {@code 1001 参数有误}，
     * 前端收到就重新从第一页拉，不需要区分原因。
     */
    public Map<String, String> decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return Map.of();
        }
        int dot = cursor.indexOf('.');
        if (dot <= 0 || dot == cursor.length() - 1) {
            throw BizException.paramInvalid("分页游标格式有误");
        }
        String body = cursor.substring(0, dot);
        String mac = cursor.substring(dot + 1);

        byte[] expected = hmac(body);
        byte[] actual;
        try {
            actual = Base64.getUrlDecoder().decode(mac);
        } catch (IllegalArgumentException e) {
            throw BizException.paramInvalid("分页游标格式有误");
        }
        if (!java.security.MessageDigest.isEqual(expected, actual)) {
            throw BizException.paramInvalid("分页游标已失效，请刷新列表");
        }

        try {
            byte[] json = Base64.getUrlDecoder().decode(body);
            Map<String, String> map = objectMapper.readValue(json, MAP_TYPE);
            return map == null ? Map.of() : map;
        } catch (Exception e) {
            throw BizException.paramInvalid("分页游标格式有误");
        }
    }

    /** 从 JWT 密钥派生游标密钥，避免复用同一把 key 做两种用途 */
    private static byte[] hkdf(String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALG));
            return mac.doFinal("cursor".getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("派生游标密钥失败", e);
        }
    }

    private byte[] hmac(String body) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(macKey);
            byte[] full = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            // 截断到 128 bit 足够（防篡改场景，不做通用 MAC），token 也更短
            byte[] out = new byte[MAC_BYTES];
            System.arraycopy(full, 0, out, 0, MAC_BYTES);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("游标签名失败", e);
        }
    }
}
