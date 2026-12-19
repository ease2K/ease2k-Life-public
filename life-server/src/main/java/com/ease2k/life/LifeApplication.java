package com.ease2k.life;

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
        "com.ease2k.life", "com.ease2k.aspect", "com.ease2k.cache", "com.ease2k.config",
        "com.ease2k.controller", "com.ease2k.handler", "com.ease2k.interceptor",
        "com.ease2k.messaging", "com.ease2k.properties", "com.ease2k.service",
        "com.ease2k.task", "com.ease2k.websocket"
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
