package com.campusmarket.app.module.system.health;

import com.campusmarket.app.module.system.config.ConfigService;
import com.campusmarket.app.web.auth.PublicApi;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 业务健康检查（{@code GET /api/health}）。
 *
 * <p>与 actuator 的分工：
 * <ul>
 *   <li>{@code /actuator/health/liveness}：只判进程活着，给 docker healthcheck 用</li>
 *   <li>{@code /api/health}：判**依赖真的能用**（能读 ct_config）并回显当前资金口径，
 *       给人工排障与上线后冒烟用</li>
 * </ul>
 *
 * <p>刻意回显费率与最低可售价：上线后第一件事就是确认「服务费按预期算」，
 * 如果只能看到 {@code status:UP}，还得登库去查配置。
 */
@Tag(name = "health", description = "健康检查")
@PublicApi
@RestController
@RequestMapping("/health")
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);

    private final ConfigService configService;

    public HealthController(ConfigService configService) {
        this.configService = configService;
    }

    @Operation(summary = "健康检查", description = "探测数据库可读性，并回显当前生效的费率口径")
    @GetMapping
    public Result<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("app", "campus-market");

        long begin = System.nanoTime();
        boolean dbOk;
        int configCount = 0;
        try {
            configCount = configService.snapshot().size();
            dbOk = configCount > 0;
        } catch (RuntimeException e) {
            dbOk = false;
            log.error("健康检查：读取 ct_config 失败", e);
        }
        // 必须转 int：Long 会被全局 JacksonConfig 序列化成字符串，而耗时应该是数字
        int costMs = (int) ((System.nanoTime() - begin) / 1_000_000);

        body.put("status", dbOk ? "UP" : "DOWN");
        body.put("db", Map.of("ok", dbOk, "configCount", configCount, "costMs", costMs));

        if (dbOk) {
            Map<String, Object> fee = new LinkedHashMap<>();
            fee.put("rate", configService.feeRate().toPlainString());
            fee.put("min", configService.feeMin().toPlainString());
            fee.put("minProductPrice", configService.minProductPrice().toPlainString());
            body.put("fee", fee);
        }

        body.put("serverTime", LocalDateTime.now().withNano(0).toString().replace('T', ' '));
        return Result.ok(body);
    }
}
