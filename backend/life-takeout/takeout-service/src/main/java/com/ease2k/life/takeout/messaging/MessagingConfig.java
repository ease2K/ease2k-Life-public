package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.message.MessageEnvelope.Destination;
import com.ease2k.life.takeout.message.OutboxMessage;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.util.backoff.FixedBackOff;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 按目标开关创建消息通道，共享应用级路由。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "ease2k.messaging", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(MessagingProperties.class)
public class MessagingConfig {
    /**
     * 由 Life 容器提供门店归属校验，独立版不依赖 Life 数据表。
     * @param ownership 可选的订单归属查询
     * @return 当前应用的消息路由
     */
    @Bean
    OrderRouting orderRouting(org.springframework.beans.factory.ObjectProvider<OrderRouting.Ownership> ownership) {
        return new OrderRouting(java.util.Optional.ofNullable(ownership.getIfAvailable()));
    }

    /**
     * 消费时先恢复门店，再独立提交去重和业务变更。
     * @param mapper 发件箱映射
     * @param settings 消息配置
     * @param json 消息编解码器
     * @param routing 当前应用的消息路由
     * @param manager 外卖事务管理器
     * @return 发件箱服务
     */
    @Bean
    OutboxService outboxService(OutboxMapper mapper, MessagingProperties settings, JsonMapper json,
                                OrderRouting routing, PlatformTransactionManager manager) {
        var transaction = new org.springframework.transaction.support.TransactionTemplate(manager);
        transaction.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return new OutboxService(mapper, settings, json, routing, transaction);
    }

    /**
     * 发布者集合由两个独立开关决定。
     * @param publishers 已启用的发布器
     * @param settings 消息配置
     * @param mapper 发件箱映射
     * @param manager 外卖事务管理器
     * @param json 消息编解码器
     * @param routing 当前应用的消息路由
     * @return 发件箱调度器
     */
    @Bean
    OutboxDispatcher outboxDispatcher(List<MessagePublisher> publishers, MessagingProperties settings,
                                      OutboxMapper mapper, PlatformTransactionManager manager, JsonMapper json, OrderRouting routing) {
        return new OutboxDispatcher(publishers, settings, mapper, manager, json, routing);
    }

    /**
     * 同时启用关联确认和退回通知，避免未路由的消息被误记成功。
     */
    @Bean
    @ConditionalOnProperty(prefix = "ease2k.messaging.rabbitmq", name = "enabled", havingValue = "true")
    CachingConnectionFactory rabbitConnectionFactory(MessagingProperties settings) {
        var rabbit = settings.rabbitmq();
        var factory = new CachingConnectionFactory(rabbit.host(), rabbit.port());
        if (rabbit.username() == null || rabbit.username().isBlank()
                || rabbit.password() == null || rabbit.password().isBlank()) {
            throw new IllegalArgumentException("请设置 RabbitMQ 用户名和密码");
        }
        factory.setUsername(rabbit.username());
        factory.setPassword(rabbit.password());
        factory.setConnectionTimeout(5000);
        factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        factory.setPublisherReturns(true);
        return factory;
    }

    /**
     * 为订单消息启用强制路由和发布确认。
     * @param factory 消息连接工厂
     * @param json 消息编解码器
     * @param routing 当前应用的消息路由
     * @return 订单任务发布器
     */
    @Bean
    @ConditionalOnProperty(prefix = "ease2k.messaging.rabbitmq", name = "enabled", havingValue = "true")
    MessagePublisher rabbitPublisher(CachingConnectionFactory factory, JsonMapper json, OrderRouting routing) {
        RabbitTemplate template = new RabbitTemplate(factory);
        template.setMandatory(true);
        return new RabbitPublisher(template, json, routing);
    }

    /**
     * 限制获取元数据和等待投递的时长，避免故障时长期占用租约。
     */
    @Bean
    @ConditionalOnProperty(prefix = "ease2k.messaging.kafka", name = "enabled", havingValue = "true")
    DefaultKafkaProducerFactory<String, String> kafkaProducerFactory(MessagingProperties settings) {
        return new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, settings.kafka().bootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true,
                ProducerConfig.MAX_BLOCK_MS_CONFIG, 5000,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 5000,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 15000));
    }

    @Bean
    @ConditionalOnProperty(prefix = "ease2k.messaging.kafka", name = "enabled", havingValue = "true")
    MessagePublisher kafkaPublisher(KafkaTemplate<String, String> template) {
        // 默认失败监听会打印消息正文，改由调度器记录脱敏错误。
        template.setProducerListener(null);
        return new KafkaPublisher(template);
    }

    @Bean
    @ConditionalOnProperty(prefix = "ease2k.messaging.kafka", name = "enabled", havingValue = "true")
    KafkaTemplate<String, String> kafkaTemplate(DefaultKafkaProducerFactory<String, String> factory) {
        return new KafkaTemplate<>(factory);
    }

    /**
     * 最多重试两次后转入死信主题，避免坏消息阻塞分区。
     * @param template Kafka 发送模板
     * @param routing 当前应用的消息路由
     * @return 消费失败处理器
     */
    @Bean
    @ConditionalOnProperty(prefix = "ease2k.messaging.kafka", name = "enabled", havingValue = "true")
    CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template, OrderRouting routing) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, error) -> new org.apache.kafka.common.TopicPartition(routing.name(OrderEventService.TOPIC) + ".DLT", 0));
        // 死信发送未确认时保留原偏移量。
        recoverer.setFailIfSendResultIsError(true);
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2L));
    }

    /**
     * 单节点部署使用单副本主题。
     * @param routing 当前应用的消息路由
     * @return 订单事件主题
     */
    @Bean
    @ConditionalOnProperty(prefix = "ease2k.messaging.kafka", name = "enabled", havingValue = "true")
    NewTopic orderEventsTopic(OrderRouting routing) {
        return new NewTopic(routing.name(OrderEventService.TOPIC), 1, (short) 1);
    }

    /**
     * 保留无法自动处理的事件供排查。
     * @param routing 当前应用的消息路由
     * @return 当前应用的死信主题
     */
    @Bean
    @ConditionalOnProperty(prefix = "ease2k.messaging.kafka", name = "enabled", havingValue = "true")
    NewTopic orderEventsDltTopic(OrderRouting routing) {
        return new NewTopic(routing.name(OrderEventService.TOPIC) + ".DLT", 1, (short) 1);
    }

    /**
     * 按下单时间计算支付检查的剩余等待时间。
     * @param template RabbitMQ 发送模板
     * @param json 消息编解码器
     * @param routing 当前应用的消息路由
     */
    record RabbitPublisher(RabbitTemplate template, JsonMapper json, OrderRouting routing) implements MessagePublisher {
        public Destination type() {
            return Destination.RABBITMQ;
        }

        /**
         * 每次尝试独立关联确认，消息编号在重试时不变。
         * @param row 已领取的投递记录
         * @throws Exception 发送失败、确认超时或消息退回
         */
        public void publish(OutboxMessage row) throws Exception {
            CorrelationData correlation = new CorrelationData(row.getClaimToken());
            var message = org.springframework.amqp.core.MessageBuilder
                    .withBody(row.getPayload().getBytes(StandardCharsets.UTF_8))
                    .setMessageId(row.getMessageId()).setContentType("application/json")
                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT).build();
            String route = row.getRoutingKey();
            // 以原下单时间计算剩余 TTL，过期补发直接进入检查队列。
            if (routing.name(OrderMessages.EXCHANGE).equals(row.getDestination()) && OrderMessages.DELAY.equals(route)) {
                var event = json.readValue(row.getPayload(), com.ease2k.life.takeout.message.MessageEnvelope.class);
                long remaining = event.occurredAt().plus(OrderMessages.PAYMENT_WINDOW).toEpochMilli()
                        - System.currentTimeMillis();
                if (remaining > 0) {
                    message.getMessageProperties().setExpiration(Long.toString(remaining));
                } else {
                    route = OrderMessages.CHECK;
                }
            }
            template.send(row.getDestination(), route, message, correlation);
            var confirm = correlation.getFuture().get(10, TimeUnit.SECONDS);
            if (!confirm.ack() || correlation.getReturned() != null) {
                throw new IllegalStateException("RabbitMQ 未确认或消息被退回");
            }
        }
    }

    record KafkaPublisher(KafkaTemplate<String, String> template) implements MessagePublisher {
        public Destination type() {
            return Destination.KAFKA;
        }

        /**
         * Kafka 的路由键应使用稳定的业务对象 ID。
         */
        public void publish(OutboxMessage row) throws Exception {
            template.send(row.getDestination(), row.getRoutingKey(), row.getPayload()).get(16, TimeUnit.SECONDS);
        }
    }
}
