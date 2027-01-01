package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.service.OrderStock;
import org.springframework.beans.factory.ObjectProvider;
import com.ease2k.life.takeout.websocket.WebSocketServer;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.ease2k.life.takeout.messaging.OrderMessages.*;

/**
 * 按应用隔离订单队列及死信路由。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "ease2k.messaging", name = {"enabled", "rabbitmq.enabled"}, havingValue = "true")
public class OrderRabbitConfig {
    static final String WAITING = "ease.order.payment.delay";
    static final String TIMEOUT = "ease.order.payment.check";
    static final String NOTICES = "ease.order.notices";
    static final String FAILED = "ease.order.failed";

    /**
     * 连接建立或恢复时自动声明持久化交换机、队列和绑定。
     */
    @Bean
    RabbitAdmin orderRabbitAdmin(CachingConnectionFactory connection) {
        return new RabbitAdmin(connection);
    }

    @Bean
    RabbitOrders rabbitOrders(OutboxService outbox) {
        return new RabbitOrders(outbox);
    }

    /**
     * 到期任务进入检查队列，消费失败进入终止队列，避免死信循环。
     * @param routing 当前应用的消息路由
     * @return 订单交换机、队列和绑定
     */
    @Bean
    Declarables orderBindings(OrderRouting routing) {
        var exchange = new DirectExchange(routing.name(EXCHANGE));
        var delay = QueueBuilder.durable(routing.name(WAITING)).ttl(Math.toIntExact(PAYMENT_WINDOW.toMillis()))
                .deadLetterExchange(routing.name(EXCHANGE)).deadLetterRoutingKey(CHECK).build();
        var checks = workQueue(routing.name(TIMEOUT), routing.name(FAILED));
        var notices = workQueue(routing.name(NOTICES), routing.name(FAILED));
        var failed = new Queue(routing.name(FAILED));
        return new Declarables(exchange, delay, checks, notices, failed,
                BindingBuilder.bind(delay).to(exchange).with(DELAY),
                BindingBuilder.bind(checks).to(exchange).with(CHECK),
                BindingBuilder.bind(notices).to(exchange).with(NEW),
                BindingBuilder.bind(notices).to(exchange).with(REMINDER));
    }

    /**
     * 使用默认交换机按队列名隔离失败消息。
     * @param name 工作队列名
     * @param failed 失败队列名
     * @return 持久化工作队列
     */
    private Queue workQueue(String name, String failed) {
        return QueueBuilder.durable(name).deadLetterExchange("").deadLetterRoutingKey(failed).build();
    }

    /**
     * 超时检查单独消费，避免受通知慢连接影响。
     * @param factory 消息连接工厂
     * @param outbox 消费事务服务
     * @param orders 订单映射
     * @param sockets 商户通知连接
     * @param events 订单事件服务
     * @param routing 当前应用的消息路由
     * @param stock 联合部署的库存服务
     * @return 独立消费容器
     */
    @Bean
    SimpleMessageListenerContainer orderTimeoutListener(CachingConnectionFactory factory, OutboxService outbox,
                                                         OrderMapper orders, WebSocketServer sockets, OrderEventService events,
                                                         OrderRouting routing, ObjectProvider<OrderStock> stock) {
        return listener(factory, routing.name(TIMEOUT), new OrderConsumer(outbox, orders, sockets, events, stock.getIfAvailable()));
    }

    /**
     * 新订单与催单使用同一通知队列。
     * @param factory 消息连接工厂
     * @param outbox 消费事务服务
     * @param orders 订单映射
     * @param sockets 商户通知连接
     * @param events 订单事件服务
     * @param routing 当前应用的消息路由
     * @param stock 联合部署的库存服务
     * @return 独立消费容器
     */
    @Bean
    SimpleMessageListenerContainer orderNoticeListener(CachingConnectionFactory factory, OutboxService outbox,
                                                        OrderMapper orders, WebSocketServer sockets, OrderEventService events,
                                                         OrderRouting routing, ObjectProvider<OrderStock> stock) {
        return listener(factory, routing.name(NOTICES), new OrderConsumer(outbox, orders, sockets, events, stock.getIfAvailable()));
    }

    /**
     * 中间件暂时不可用时允许启动并后台重连，数据库仍可接受订单。
     */
    private SimpleMessageListenerContainer listener(CachingConnectionFactory factory, String queue, OrderConsumer consumer) {
        var container = new SimpleMessageListenerContainer(factory);
        container.setQueueNames(queue);
        container.setAcknowledgeMode(AcknowledgeMode.MANUAL);
        container.setPrefetchCount(1);
        container.setMissingQueuesFatal(false);
        container.setMessageListener(consumer);
        return container;
    }
}
