package com.campusmarket.app.support.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * 联系方式的对称加密（{@code ct_product.contact_phone_cipher} / {@code ct_wanted.*}）。
 *
 * <p><b>为什么必须加密而不是直接存明文</b>：手机号属于个人信息，库被拖走后明文手机号可以直接
 * 用于撞库与电销；密文至少让攻击者还需要另外拿到密钥。同时接口<b>任何时候都不返回明文</b>
 * ——只有 {@code GET /products/{id}/contact}（需登录 + 每日 20 次）与订单详情（支付后）才解出来。
 *
 * <p>算法用 <b>AES-256-GCM</b>：自带完整性校验，密文被改一个字节解密就抛异常，
 * 不会解出一串乱码当手机号返回给用户。存库格式 {@code [12 字节 IV][密文|16 字节 tag]}，
 * 每个值独立随机 IV（GCM 复用 IV 会直接泄漏明文异或值）。
 *
 * <p><b>密钥来源</b>：优先 {@code cm.crypto.contact-key}（生产应独立配置，便于单独轮换）；
 * 未配置时从 {@code cm.jwt.secret} 派生。派生而不是报错，是为了让本地开发与首次部署不需要
 * 多准备一个环境变量 —— 但换 JWT 密钥会让历史密文解不开，**生产必须显式配置**，
 * 启动日志里会打一行提醒。
 */
@Component
public class ContactCipher {

    private static final Logger log = LoggerFactory.getLogger(ContactCipher.class);

    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final String HMAC_ALG = "HmacSHA256";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_BYTES = 32;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public ContactCipher(@Value("${cm.crypto.contact-key:}") String configured,
                         @Value("${cm.jwt.secret}") String jwtSecret) {
        byte[] material = resolveKeyMaterial(configured, jwtSecret);
        if (material.length != KEY_BYTES) {
            throw new IllegalStateException("联系方式加密密钥必须是 32 字节（AES-256），当前 " + material.length + " 字节");
        }
        this.key = new SecretKeySpec(material, "AES");
    }

    private static byte[] resolveKeyMaterial(String configured, String jwtSecret) {
        if (configured != null && !configured.isBlank()) {
            // 支持 base64（推荐，方便用 openssl rand -base64 32 生成）与裸 32 字符两种写法
            try {
                byte[] decoded = Base64.getDecoder().decode(configured.trim());
                if (decoded.length == KEY_BYTES) {
                    return decoded;
                }
            } catch (IllegalArgumentException ignored) {
                // 不是 base64 就按原始字节处理
            }
            byte[] raw = configured.trim().getBytes(StandardCharsets.UTF_8);
            if (raw.length == KEY_BYTES) {
                return raw;
            }
            throw new IllegalStateException(
                    "cm.crypto.contact-key 需为 32 字节密钥或其 base64，当前长度不合规；生成方式：openssl rand -base64 32");
        }
        if (jwtSecret == null || jwtSecret.isBlank()) {
            throw new IllegalStateException("cm.jwt.secret 与 cm.crypto.contact-key 均为空，无法加密联系方式");
        }
        log.warn("未配置 cm.crypto.contact-key，联系方式加密密钥从 JWT 密钥派生。"
                + "生产环境建议显式配置独立密钥：更换 JWT 密钥会导致历史密文无法解密");
        return hmac(jwtSecret, "contact-cipher");
    }

    private static byte[] hmac(String material, String info) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(material.getBytes(StandardCharsets.UTF_8), HMAC_ALG));
            return mac.doFinal(info.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("派生联系方式密钥失败", e);
        }
    }

    /** 加密；入参为空返回 {@code null}（数据库列本身允许 NULL，不要用空数组占位） */
    public byte[] encrypt(String plain) {
        if (plain == null || plain.isBlank()) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.trim().getBytes(StandardCharsets.UTF_8));

            byte[] out = new byte[IV_BYTES + encrypted.length];
            System.arraycopy(iv, 0, out, 0, IV_BYTES);
            System.arraycopy(encrypted, 0, out, IV_BYTES, encrypted.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("联系方式加密失败", e);
        }
    }

    /**
     * 解密。密钥换过或密文损坏会抛 {@link IllegalStateException} ——
     * 调用方应回退到「未填写」而不是把异常冒给用户。
     */
    public String decrypt(byte[] stored) {
        if (stored == null || stored.length <= IV_BYTES) {
            return null;
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORM);
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(TAG_BITS, Arrays.copyOfRange(stored, 0, IV_BYTES)));
            byte[] plain = cipher.doFinal(Arrays.copyOfRange(stored, IV_BYTES, stored.length));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            log.error("联系方式解密失败（密钥可能已轮换），密文长度={}", stored.length, e);
            throw new IllegalStateException("联系方式解密失败", e);
        }
    }

    /**
     * 手机号后 4 位（{@code contact_phone_tail}）。用于详情页展示「138****8000」之外的
     * 弱提示，以及后台排查时肉眼识别，不需要解密。
     */
    public static String tailOf(String phone) {
        if (phone == null) {
            return null;
        }
        String trimmed = phone.trim();
        if (trimmed.length() < 4) {
            return null;
        }
        return trimmed.substring(trimmed.length() - 4);
    }

    /**
     * 手机号哈希（{@code ct_user.phone_hash}，SHA-256(phone+pepper)）。
     * 用途：绑定前查重（「该手机号已绑定其他账号」）、登录时按手机号匹配。
     * 加 pepper 是为了防彩虹表反推；pepper 存环境变量不落库。
     */
    public String hashPhone(String phone, String pepper) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String material = phone.trim() + (pepper == null ? "" : pepper);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(material.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
