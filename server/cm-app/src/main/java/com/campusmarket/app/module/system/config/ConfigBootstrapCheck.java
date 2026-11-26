package com.campusmarket.app.module.system.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动期参数自检。
 *
 * <p>对应上一代项目最贵的那个教训：脚本提交了、生产没执行、代码读配置读空、
 * 表现是「后台改了没用」而不是报错，拖了一个月才被发现。
 */
@Component
public class ConfigBootstrapCheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ConfigBootstrapCheck.class);

    private final ConfigService configService;

    public ConfigBootstrapCheck(ConfigService configService) {
        this.configService = configService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            configService.validateRequiredKeys();
        } catch (IllegalStateException e) {
            log.error("启动自检未通过，进程退出：{}", e.getMessage());
            throw e;
        }
    }
}
