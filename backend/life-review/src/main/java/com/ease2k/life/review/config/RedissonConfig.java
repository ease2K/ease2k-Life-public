package com.ease2k.life.review.config;

import java.util.Objects;
import org.redisson.Redisson;
import org.redisson.config.ConstantDelay;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.boot.data.redis.autoconfigure.DataRedisConnectionDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * 缓存与秒杀分布式锁使用与订单流相同的单机 Redis 和逻辑库
 */
@Configuration(proxyBeanMethods = false)
public class RedissonConfig {

    // 连接、命令、重试间隔均为毫秒，限制 Redis 故障时单次阻塞。
    @Value("${review.redisson.connect-timeout-ms:1000}")
    private int connectTimeout;
    @Value("${review.redisson.timeout-ms:1000}")
    private int timeout;
    @Value("${review.redisson.retry-attempts:1}")
    private int retryAttempts;
    @Value("${review.redisson.retry-interval-ms:200}")
    private int retryInterval;

    /**
     * 首次用锁时建立连接，应用关闭时释放客户端线程和连接池
     * @param details Spring Boot 解析的 Redis 连接信息
     * @return 缓存和秒杀消费者共用的锁客户端
     */
    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(DataRedisConnectionDetails details) {
        var server = Objects.requireNonNull(details.getStandalone());
        var config = new Config();
        config.setLazyInitialization(true);
        // Boot 4 将 TLS 配置移到连接详情，仍按实际连接选择协议。
        String scheme = details.getSslBundle() == null ? "redis://" : "rediss://";
        var single = config.useSingleServer()
                .setAddress(scheme + server.getHost() + ":" + server.getPort())
                .setDatabase(server.getDatabase())
                .setConnectTimeout(connectTimeout)
                .setTimeout(timeout)
                .setRetryAttempts(retryAttempts)
                .setRetryDelay(new ConstantDelay(Duration.ofMillis(retryInterval)))
                .setConnectionMinimumIdleSize(1)
                .setConnectionPoolSize(8)
                .setSubscriptionConnectionMinimumIdleSize(1);
        // 本地测试允许空密码，避免向未启用认证的 Redis 发送 AUTH。
        if (StringUtils.hasText(details.getPassword())) {
            single.setUsername(details.getUsername());
            single.setPassword(details.getPassword());
        }
        return Redisson.create(config);
    }
}
