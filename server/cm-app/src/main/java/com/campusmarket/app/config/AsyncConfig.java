package com.campusmarket.app.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步执行器。目前只服务「浏览数 +1」这类**丢了也不影响交易**的旁路动作。
 *
 * <p>为什么不给每个旁路动作单独建池：2 vCPU 机器上多池只会让线程数失去上界。
 * 统一一个 2–4 线程的池，队列满了就丢并打日志——浏览数少记几次没人会发现，
 * 但为了记浏览数把 Tomcat 线程拖住，整个首页就卡了。
 *
 * <p><b>拒绝策略用 DiscardPolicy 而不是 CallerRunsPolicy</b>：后者会把任务回退到
 * 调用线程（也就是 Tomcat 工作线程）执行，等于「异步」失效，高峰期直接把请求线程池拖满。
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    public static final String BIZ_EXECUTOR = "bizExecutor";

    @Bean(BIZ_EXECUTOR)
    public ThreadPoolTaskExecutor bizExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("mk-biz-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy() {
            @Override
            public void rejectedExecution(Runnable r, ThreadPoolExecutor e) {
                log.warn("异步任务队列已满，丢弃一次（不影响主流程）");
            }
        });
        // 关机时给 5 秒把已入队的任务跑完，避免浏览数丢一批；超时就放弃
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        return executor;
    }
}
