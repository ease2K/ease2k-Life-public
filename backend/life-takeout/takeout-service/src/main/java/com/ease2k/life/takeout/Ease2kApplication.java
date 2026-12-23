package com.ease2k.life.takeout;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * 独立外卖启动入口，仅扫描外卖模块。
 */
@SpringBootApplication
@EnableTransactionManagement //开启注解方式的事务管理
@EnableResilientMethods //支持联动更新遇到数据库锁冲突时重试
@EnableScheduling
@Slf4j
public class Ease2kApplication {
    /**
     * 启动独立外卖服务。
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(Ease2kApplication.class, args);
        log.info("server started");
    }
}
