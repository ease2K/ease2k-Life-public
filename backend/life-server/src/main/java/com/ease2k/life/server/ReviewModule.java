package com.ease2k.life.server;

import com.ease2k.life.takeout.exception.ShopStatusException;
import com.ease2k.life.review.Ease2kReviewApplication;
import com.ease2k.life.review.service.ShopStatusReader;
import com.ease2k.life.review.service.TakeoutStatusClient;
import com.ease2k.life.review.service.TakeoutStatusClient.Status;
import com.ease2k.life.takeout.service.ShopStatusService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator;

/**
 * 点评使用完整类名注册组件，避免与外卖的用户、店铺及异常处理器重名。
 */
@Configuration(proxyBeanMethods = false)
@ComponentScan(basePackages = "com.ease2k.life.review",
        nameGenerator = FullyQualifiedAnnotationBeanNameGenerator.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                classes = {Ease2kReviewApplication.class, TakeoutStatusClient.class}))
public class ReviewModule {
    /**
     * 同进程调用复用下单时的状态判断，保留上游不可用与打烊的区别。
     * @param shop 外卖门店服务
     * @return 只读营业状态适配器
     */
    @Bean
    public ShopStatusReader localShopStatus(ShopStatusService shop) {
        return ignored -> {
            try {
                return switch (shop.getStatus()) {
                    case 1 -> Status.OPEN;
                    case 0 -> Status.CLOSED;
                    default -> Status.UNKNOWN;
                };
            } catch (ShopStatusException unavailable) {
                return Status.UNKNOWN;
            }
        };
    }
}
