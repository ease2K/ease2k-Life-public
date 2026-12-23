package com.ease2k.life.server;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 在连接池、消息消费者和定时任务启动前阻止误用原项目存储。
 */
@Component
public class StorageGuard implements BeanFactoryPostProcessor, EnvironmentAware {
    private Environment env;

    /**
     * 读取各配置源合并后的实际参数。
     * @param environment 运行环境
     */
    @Override
    public void setEnvironment(Environment environment) {
        this.env = environment;
    }

    /**
     * 启用消息时必须装配订单归属校验，禁止回退到独立版通道。
     * @param factory 单体容器
     * @throws IllegalStateException 存储未隔离或消息开关不兼容
     */
    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory factory) {
        String takeout = env.getRequiredProperty("spring.datasource.url").split("[?]")[0];
        String review = env.getRequiredProperty("life.review.jdbc-url").split("[?]")[0];
        boolean isolatedTest = takeout.endsWith("/p3_test") && review.endsWith("/review_sale_test");
        if (!isolatedTest && (!takeout.endsWith("/ease2k_life_takeout") || !review.endsWith("/ease2k_life_review"))) {
            throw new IllegalStateException("请使用 Life 专用的外卖和点评数据库");
        }
        if (env.getProperty("spring.data.redis.database", Integer.class, 0) == 0
                || env.containsProperty("spring.data.redis.url") || env.containsProperty("spring.datasource.hikari.jdbc-url")) {
            throw new IllegalStateException("请检查 Life 独立存储配置，禁止覆盖连接地址或使用 Redis 0 号库");
        }
        if (env.getProperty("ease2k.messaging.enabled", Boolean.class, false)
                && !factory.containsBeanDefinition("lifeOrderOwnership")) {
            throw new IllegalStateException("Life 消息缺少门店归属校验");
        }
    }
}
