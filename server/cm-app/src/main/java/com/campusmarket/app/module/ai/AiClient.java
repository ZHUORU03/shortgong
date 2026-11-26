package com.campusmarket.app.module.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 火山引擎 Coding Plan 文本模型客户端（chat completions）。
 *
 * <p><b>端点必须是 {@code /api/coding/v3}</b>：标准 {@code /api/v3} 对该订阅模型报
 * {@code ModelNotOpen}（原项目实测）。glm 系模型**不能**加 thinking disabled 参数（会 400），
 * doubao 系才需要按模型名前缀加——本客户端只服务 glm，不透传额外参数。
 *
 * <p><b>失败一律抛 {@link AiException}</b>，由 {@code AiService} 捕获后降级规则模板；
 * HTTP 绝不进事务、绝不阻断发布（FR-1003）。
 */
@Component
public class AiClient {

    private static final Logger log = LoggerFactory.getLogger(AiClient.class);

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int timeoutMs;
    private final HttpClient http;
    private final ObjectMapper objectMapper;

    public AiClient(@Value("${cm.ai.base-url}") String baseUrl,
                    @Value("${cm.ai.api-key:}") String apiKey,
                    @Value("${cm.ai.model}") String model,
                    @Value("${cm.ai.timeout-ms:8000}") int timeoutMs,
                    ObjectMapper objectMapper) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model;
        this.timeoutMs = timeoutMs;
        this.objectMapper = objectMapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.min(timeoutMs, 3000)))
                .build();
    }

    /** 是否具备调用条件（key 已配置且总开关打开由配置侧决定；这里只看 key） */
    public boolean available() {
        return !apiKey.isBlank();
    }

    public String model() {
        return model;
    }

    /**
     * 单轮对话。返回首条回复文本；任何失败抛 {@link AiException}。
     */
    public String chat(String systemPrompt, String userPrompt) {
        if (!available()) {
            throw new AiException("AI key 未配置");
        }
        long start = System.currentTimeMillis();
        try {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "messages", List.of(
                            Map.of("role", "system", "content", systemPrompt),
                            Map.of("role", "user", "content", userPrompt)),
                    // glm-5.3-flash 默认带思考（reasoning_content），思考 token 也计入 max_tokens；
                    // 500 会被思考全部吃掉 → content 空/超时。实测 2000 才能完整出正文（思考约 600）。
                    // glm 不支持 thinking.type=disabled（400 InvalidParameter，实测），不能关只能给足。
                    "max_tokens", 2000,
                    "temperature", 0.6);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();

            HttpResponse<String> resp = http.send(request, HttpResponse.BodyHandlers.ofString());
            long cost = System.currentTimeMillis() - start;
            if (resp.statusCode() != 200) {
                throw new AiException("HTTP " + resp.statusCode() + " " + truncate(resp.body()));
            }
            JsonNode root = objectMapper.readTree(resp.body());
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.asText().isBlank()) {
                throw new AiException("空回复 " + truncate(resp.body()));
            }
            log.info("AI 调用成功 model={} costMs={} len={}", model, cost, content.asText().length());
            return content.asText();
        } catch (AiException e) {
            throw e;
        } catch (Exception e) {
            long cost = System.currentTimeMillis() - start;
            throw new AiException("AI 调用失败(" + cost + "ms): " + e.getMessage(), e);
        }
    }

    private static String truncate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    /** AI 调用失败（网络/超时/HTTP 错误/空回复） */
    public static class AiException extends RuntimeException {
        public AiException(String message) {
            super(message);
        }

        public AiException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
