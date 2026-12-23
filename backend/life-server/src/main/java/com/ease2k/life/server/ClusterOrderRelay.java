package com.ease2k.life.server;

import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.websocket.OrderNotice;
import com.ease2k.life.takeout.websocket.WebSocketServer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Redis 仅向在线实例广播事件标识，断线期间的通知仍由通知中心提供。
 */
@Slf4j
@Configuration(value = "clusterOrderRelay", proxyBeanMethods = false)
@ConditionalOnProperty(name = "life.cluster.enabled", havingValue = "true")
public class ClusterOrderRelay implements Consumer<OrderNotice> {
    // Redis 频道跨逻辑库共享，必须显式区分环境并排除本机回声。
    private final String source = UUID.randomUUID().toString();
    private final String channel;
    private final StringRedisTemplate redis;
    private final JdbcTemplate db;
    private final ObjectProvider<WebSocketServer> sockets;

    /**
     * 延迟获取连接表，避免广播器和连接处理器循环依赖。
     * @param redis 共享 Redis
     * @param db 外卖数据源
     * @param sockets 本机连接处理器
     * @param database Life 独立逻辑库编号
     */
    public ClusterOrderRelay(StringRedisTemplate redis, JdbcTemplate db, ObjectProvider<WebSocketServer> sockets,
                             @Value("${spring.data.redis.database}") int database) {
        this.redis = redis;
        this.db = db;
        this.sockets = sockets;
        this.channel = "life:" + database + ":orders:v1";
    }

    /**
     * 订阅线程与有界订单工作线程分离，连接关闭时由容器取消订阅。
     * @param factory Redis 连接工厂
     * @param executor 本机订单通知线程池
     * @return 订单频道订阅容器
     */
    @Bean
    RedisMessageListenerContainer orderSubscribers(RedisConnectionFactory factory,
            @Qualifier("orderNotificationExecutor") Executor executor) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.setTaskExecutor(executor);
        container.setSubscriptionExecutor(new org.springframework.core.task.SimpleAsyncTaskExecutor("order-sub-"));
        container.addMessageListener((message, pattern) ->
                receive(new String(message.getBody(), StandardCharsets.UTF_8)), new ChannelTopic(channel));
        return container;
    }

    /**
     * 普通通知已经提交，MQ 消费仍在事务中时延至提交后再广播。
     * @param notice 本机通知
     */
    @Override
    public void accept(OrderNotice notice) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publish(notice);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 回滚时不触发远端响铃。
             */
            @Override
            public void afterCommit() {
                publish(notice);
            }
        });
    }

    /**
     * 不传令牌、订单号和正文，转发失败不影响已提交交易和本机通知。
     * @param notice 已提交的通知
     */
    private void publish(OrderNotice notice) {
        try {
            redis.convertAndSend(channel, source + ":" + notice.type() + ":" + notice.orderId());
        } catch (RuntimeException failure) {
            log.warn("订单通知跨实例转发失败，异常类型 {}", failure.getClass().getSimpleName());
        }
    }

    /**
     * 从本地业务库重建通知，员工归属、权限和凭据版本仍由连接处理器逐项复核。
     * @param payload 来源实例、事件类型和订单主键
     */
    void receive(String payload) {
        if (!payload.matches("[a-f0-9-]{36}:[12]:[1-9][0-9]{0,18}") || payload.startsWith(source + ":")) return;
        String[] parts = payload.split(":");
        long id;
        try {
            id = Long.parseLong(parts[2]);
        } catch (NumberFormatException overflow) {
            return;
        }
        var numbers = db.queryForList("SELECT number FROM life_orders WHERE id=? AND status=? AND pay_status=?",
                String.class, id, Orders.TO_BE_CONFIRMED, Orders.PAID);
        if (numbers.isEmpty()) return;
        Orders order = new Orders();
        order.setId(id);
        order.setNumber(numbers.getFirst());
        sockets.getObject().deliverLocal("1".equals(parts[1])
                ? OrderNotice.newOrder(order, order.getNumber()) : OrderNotice.reminder(order));
    }
}
