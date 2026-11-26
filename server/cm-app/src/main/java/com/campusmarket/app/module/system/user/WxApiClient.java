package com.campusmarket.app.module.system.user;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.Map;

/**
 * 微信小程序服务端接口。
 *
 * <p>只做一件事：{@code code2session}。**不做 {@code access_token} 的缓存管理**——
 * 那是发订阅消息才需要的能力（阶段 7 的消息模块），现在引进来只是一份没人读的 Redis 缓存。
 *
 * <p>超时是硬要求：微信侧抖动时如果线程无限等，Tomcat 80 个线程会在几秒内被吸干，
 * 表现为「整个小程序打不开」。所以连接 3s / 读取 5s，且失败立刻折叠成 1101。
 */
@Component
public class WxApiClient {

    private static final Logger log = LoggerFactory.getLogger(WxApiClient.class);

    private final RestClient restClient;
    private final String appid;
    private final String secret;
    private final String stableTokenUrl;
    private final org.springframework.data.redis.core.StringRedisTemplate redisTemplate;

    public WxApiClient(@Value("${cm.wechat.appid}") String appid,
                       @Value("${cm.wechat.app-secret}") String secret,
                       @Value("${cm.wechat.connect-timeout-ms:3000}") long connectTimeoutMs,
                       @Value("${cm.wechat.read-timeout-ms:5000}") long readTimeoutMs,
                       @Value("${cm.wechat.stable-token-url}") String stableTokenUrl,
                       org.springframework.data.redis.core.StringRedisTemplate redisTemplate) {
        this.appid = appid;
        this.secret = secret;
        this.stableTokenUrl = stableTokenUrl;
        this.redisTemplate = redisTemplate;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * 用 {@code wx.login} 的 code 换 openid。
     *
     * @param code 一次性凭证，5 分钟有效且只能用一次
     * @throws BizException 1101 —— 所有失败（code 无效/已用/微信不可达/配置缺失）都折叠成它，
     *                      前端动作统一是「重新 wx.login」，不需要区分
     */
    public WxSession code2Session(String code) {
        if (appid == null || appid.isBlank() || secret == null || secret.isBlank()) {
            // 配置缺失是部署问题，不能伪装成「code 无效」让用户重试到死，必须进 ERROR 日志
            log.error("WX_APPID / WX_APP_SECRET 未配置，无法完成登录");
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "登录服务未配置，请联系管理员");
        }
        if (code == null || code.isBlank()) {
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID);
        }

        String url = UriComponentsBuilder
                .fromUriString("https://api.weixin.qq.com/sns/jscode2session")
                .queryParam("appid", appid)
                .queryParam("secret", secret)
                .queryParam("js_code", code)
                .queryParam("grant_type", "authorization_code")
                .build()
                .toUriString();

        WxSessionResponse response;
        try {
            response = restClient.get().uri(url)
                    // 微信错误响应（appid 非法/白名单外 IP）返回 Content-Type: text/plain，
                    // 默认转换器按声明类型找 JSON converter 会抛 HttpMessageNotReadableException；
                    // 先按 String 收下，再手动反序列化——错误信息也能进日志，而不是「服务不可用」
                    .exchange((req, res) -> {
                        String raw = res.getBody() == null ? "" : new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                        try {
                            return new com.fasterxml.jackson.databind.ObjectMapper()
                                    .readValue(raw, WxSessionResponse.class);
                        } catch (Exception parseEx) {
                            log.warn("code2session 响应非 JSON（{}）：{}", res.getStatusCode(), raw);
                            return null;
                        }
                    });
        } catch (ResourceAccessException e) {
            log.warn("调用 code2session 超时/网络不可达：{}", e.getMessage());
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "登录服务暂不可用，请稍后重试");
        } catch (RestClientException e) {
            log.warn("调用 code2session 失败：{}", e.getMessage());
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "登录服务暂不可用，请稍后重试");
        }

        if (response == null || response.openid() == null || response.openid().isBlank()) {
            log.warn("code2session 返回无效：errcode={} errmsg={}",
                    response == null ? null : response.errcode(),
                    response == null ? null : response.errmsg());
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID);
        }
        // session_key 不落库也不用（不接手机号解密），直接丢弃——留着只会成为泄露面
        return new WxSession(response.openid(), response.unionid());
    }

    public record WxSession(String openid, String unionid) {
    }

    // ------------------------------------------------------------------ 手机号

    /** access_token 的 Redis 键。提前 5 分钟过期，避免边界并发拿到刚失效的 token */
    private static final String ACCESS_TOKEN_KEY = "mk:wechat:access-token";
    private static final long ACCESS_TOKEN_TTL_SEC = 7000; // 官方 7200s，留 200s 提前量

    /**
     * 获取稳定 access_token（用于 getPhoneNumber 等需要 access_token 的接口）。
     * 用 getStableAccessToken：它不把 IP 加入白名单依赖、单次限频、适合服务端固定 IP。
     * 缓存进 Redis（fail 后不缓存，直接抛错让上层折叠成「稍后重试」）。
     */
    public String accessToken() {
        String cached = redisTemplate.opsForValue().get(ACCESS_TOKEN_KEY);
        if (cached != null && !cached.isBlank()) {
            return cached;
        }
        if (appid == null || appid.isBlank() || secret == null || secret.isBlank()) {
            log.error("WX_APPID / WX_APP_SECRET 未配置，无法获取 access_token");
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "登录服务未配置，请联系管理员");
        }

        Map<String, Object> body = Map.of(
                "grant_type", "client_credential",
                "appid", appid,
                "secret", secret);
        String token;
        try {
            // 实测（2026-10-26）：Map 走转换器 + HttpURLConnection keep-alive 时，
            // 微信 stable_token 偶发返回空 body（"No content to map due to end-of-input"）。
            // curl/wget 同参数必成功——差异在连接复用。手动序列化 + Connection: close 规避。
            String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
            String raw = restClient.post().uri(stableTokenUrl)
                    .header("Content-Type", "application/json")
                    .header("Connection", "close")
                    .body(json)
                    .exchange((req, res) -> {
                        byte[] b = res.getBody() == null ? new byte[0] : res.getBody().readAllBytes();
                        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
                    });
            if (raw == null || raw.isBlank()) {
                log.warn("getStableAccessToken 返回空 body（重试一次）");
                raw = restClient.post().uri(stableTokenUrl)
                        .header("Content-Type", "application/json")
                        .header("Connection", "close")
                        .body(json)
                        .exchange((req, res) -> {
                            byte[] b = res.getBody() == null ? new byte[0] : res.getBody().readAllBytes();
                            return new String(b, java.nio.charset.StandardCharsets.UTF_8);
                        });
            }
            if (raw == null || raw.isBlank()) {
                log.warn("getStableAccessToken 二次重试仍空 body");
                throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "登录服务暂不可用，请稍后重试");
            }
            StableTokenResponse r = new com.fasterxml.jackson.databind.ObjectMapper().readValue(raw, StableTokenResponse.class);
            token = r.accessToken();
            if (token == null || token.isBlank()) {
                log.warn("getStableAccessToken 失败：errcode={} errmsg={}", r.errcode(), r.errmsg());
                throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "获取登录凭证失败，请稍后重试");
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("调用 getStableAccessToken 失败：{}", e.getMessage());
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "登录服务暂不可用，请稍后重试");
        }
        // 缓存；Redis 挂了 set 会抛，这里 catch 后仍返回 token（本次请求可用，只是不缓存）
        try {
            redisTemplate.opsForValue().set(ACCESS_TOKEN_KEY, token, Duration.ofSeconds(ACCESS_TOKEN_TTL_SEC));
        } catch (Exception e) {
            log.warn("缓存 access_token 失败（Redis 不可用？）：{}", e.getMessage());
        }
        return token;
    }

    /**
     * 用 {@code button open-type=getPhoneNumber} 返回的 code 换取手机号。
     *
     * @param phoneCode 前端 getPhoneNumber 回调里的 {@code e.detail.code}，5 分钟有效、一次性
     * @return 明文手机号（只在本方法内短暂存在，调用方立即加密落库，禁止落日志）
     */
    public String getPhoneNumber(String phoneCode) {
        if (phoneCode == null || phoneCode.isBlank()) {
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "手机号授权凭证缺失");
        }
        String token = accessToken();
        Map<String, Object> body = Map.of("code", phoneCode);
        String url = "https://api.weixin.qq.com/wxa/business/getuserphonenumber?access_token=" + token;
        try {
            // 与 accessToken() 同款规避：手动序列化 + Connection: close（keep-alive 空响应问题）
            String json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
            String raw = restClient.post().uri(url)
                    .header("Content-Type", "application/json")
                    .header("Connection", "close")
                    .body(json)
                    .exchange((req, res) -> {
                        byte[] b = res.getBody() == null ? new byte[0] : res.getBody().readAllBytes();
                        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
                    });
            PhoneNumberResponse r = new com.fasterxml.jackson.databind.ObjectMapper().readValue(raw, PhoneNumberResponse.class);
            if (r.errcode() != null && r.errcode() != 0) {
                log.warn("getuserphonenumber 失败：errcode={} errmsg={}", r.errcode(), r.errmsg());
                throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "手机号授权失败，请重试");
            }
            PhoneInfo info = r.phoneInfo();
            if (info == null || info.phoneNumber() == null || info.phoneNumber().isBlank()) {
                throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "手机号授权失败，请重试");
            }
            return info.phoneNumber();
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("调用 getuserphonenumber 失败：{}", e.getMessage());
            throw new BizException(ErrorCode.LOGIN_CODE_INVALID, "手机号授权服务暂不可用，请稍后重试");
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record StableTokenResponse(@JsonProperty("access_token") String accessToken,
                               @JsonProperty("expires_in") Integer expiresIn,
                               Integer errcode, String errmsg) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PhoneNumberResponse(Integer errcode, String errmsg,
                               @JsonProperty("phone_info") PhoneInfo phoneInfo) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PhoneInfo(@JsonProperty("phoneNumber") String phoneNumber,
                     @JsonProperty("purePhoneNumber") String purePhoneNumber,
                     @JsonProperty("countryCode") String countryCode) {
    }

    /**
     * 微信响应用 {@code @JsonIgnoreProperties} 兜底：微信随时可能加字段，
     * 未知字段让 Jackson 抛错的话，一次微信侧升级就能打挂登录。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record WxSessionResponse(String openid,
                             @JsonProperty("session_key") String sessionKey,
                             String unionid,
                             Integer errcode,
                             String errmsg) {
    }
}
