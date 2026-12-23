package com.ease2k.life.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Life 唯一启动入口。外卖模块只扫描业务包，点评模块由独立配置导入。
 */
@EnableScheduling
@EnableResilientMethods
@EnableTransactionManagement
@SpringBootApplication(scanBasePackages = {
        "com.ease2k.life.server", "com.ease2k.life.user", "com.ease2k.life.merchant", "com.ease2k.life.marketing",
        "com.ease2k.life.takeout.aspect", "com.ease2k.life.takeout.cache", "com.ease2k.life.takeout.config",
        "com.ease2k.life.takeout.controller", "com.ease2k.life.takeout.handler", "com.ease2k.life.takeout.interceptor",
        "com.ease2k.life.takeout.messaging", "com.ease2k.life.takeout.properties", "com.ease2k.life.takeout.service",
        "com.ease2k.life.takeout.task", "com.ease2k.life.takeout.websocket"
}, excludeName = {
        "org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration",
        "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration",
        "com.github.pagehelper.autoconfigure.PageHelperAutoConfiguration"
})
public class LifeApplication {
    /**
     * 在同一 Spring 容器中启动点评、外卖及后台任务。
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(LifeApplication.class, args);
    }
}
