package com.ease2k.life.review;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 独立点评只装配社区服务和关联业务的点评组件，排除依赖外卖库的门店配置。
 */
// 独立点评的旧商铺接口也必须经过申请和归属检查。
@org.springframework.context.annotation.Import({com.ease2k.life.merchant.MerchantLifeShopService.class,
        com.ease2k.life.merchant.ReviewCatalogService.class})
@EnableScheduling
@MapperScan({"com.ease2k.life.review.mapper",
        "com.ease2k.life.user.mapper",
        "com.ease2k.life.merchant.mapper",
        "com.ease2k.life.marketing.mapper"})
@SpringBootApplication(scanBasePackages = {"com.ease2k.life.review",
        "com.ease2k.life.user.service",
        "com.ease2k.life.merchant.service",
        "com.ease2k.life.marketing.service",
        "com.ease2k.life.user.utils",
        "com.ease2k.life.merchant.utils",
        "com.ease2k.life.marketing.utils"})
public class Ease2kReviewApplication {

    /**
     * 启动应用
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(Ease2kReviewApplication.class, args);
    }

}
