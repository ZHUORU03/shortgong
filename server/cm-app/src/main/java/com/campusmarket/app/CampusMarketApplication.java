package com.campusmarket.app;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 模块化单体启动类。
 *
 * <p>分包即分域，域之间只能通过接口调用，不允许跨域直接操作对方的表：
 * <pre>
 * module/system  账号、学校、参数、上传、后台
 * module/market  商品、分类、收藏、求购、提醒、AI
 * module/trade   订单、支付、退款、结算
 * </pre>
 *
 * <p>为什么是单体不是微服务：单机 2 vCPU / 3.5 GB，起 3 个 JVM 光 Metaspace 就吃掉 600 MB，
 * 其余全是重复的 Spring 容器开销。模块化单体保留「域边界」这个真正值钱的东西，
 * 放弃「进程隔离」这个当前用不上的东西。拆分时机见 ADR-001。
 */
@SpringBootApplication
@EnableScheduling
@MapperScan(basePackages = "com.campusmarket.app", annotationClass = org.apache.ibatis.annotations.Mapper.class)
public class CampusMarketApplication {

    static {
        /*
         * 时区必须在容器初始化前钉死。
         *
         * 容器基础镜像（eclipse-temurin:17-jre-jammy）默认是 UTC，而 MySQL 连接串写的是
         * serverTimezone=Asia/Shanghai。若 JVM 是 UTC：
         *   - 代码里 LocalDateTime.now() 得到 UTC 时间，写进 DATETIME 后比真实时间早 8 小时，
         *     商品排序、订单超时、结算到期全部错位；
         *   - 而 SQL 里的 NOW() 用的是连接时区（东八区），于是同一张表里出现两套时间。
         * 这类 bug 在本地（CST 时区）完全复现不了，只在生产暴露，所以在这里统一钉住。
         */
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
    }

    public static void main(String[] args) {
        SpringApplication.run(CampusMarketApplication.class, args);
    }
}
