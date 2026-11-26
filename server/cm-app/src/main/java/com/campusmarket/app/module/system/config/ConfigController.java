package com.campusmarket.app.module.system.config;

import com.campusmarket.app.web.auth.PublicApi;
import com.campusmarket.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公共配置。**免鉴权**（白名单接口）——首屏就要用它决定「有没有 AI 入口」「倒计时多长」。
 */
@Tag(name = "configs", description = "公共配置")
@RestController
@RequestMapping("/configs")
public class ConfigController {

    private final ConfigService configService;

    public ConfigController(ConfigService configService) {
        this.configService = configService;
    }

    @PublicApi
    @Operation(summary = "客户端公共配置", description = "免鉴权；小程序启动即调，结果可缓存到本地，下次启动先用缓存再刷新")
    @GetMapping("/public")
    public Result<PublicConfigVO> publicConfig() {
        return Result.ok(PublicConfigVO.from(configService));
    }
}
