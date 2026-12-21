package com.ease2k.review;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 点评服务启动类
 */
@MapperScan("com.ease2k.review.mapper")
@SpringBootApplication
public class Ease2kReviewApplication {

    /**
     * 启动应用
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(Ease2kReviewApplication.class, args);
    }

}
