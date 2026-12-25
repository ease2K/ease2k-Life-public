package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.message.MessageEnvelope;
import com.ease2k.life.takeout.websocket.OrderNotice;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

/**
 * 在原业务事务内选择唯一的订单通知路径，Kafka 单独开启时仍使用本地事件。
 */
@Component
public class OrderMessages {
    public static final Duration PAYMENT_WINDOW = Duration.ofMinutes(15);
    static final String EXCHANGE = "ease.order";
    static final String DELAY = "payment.delay";
    static final String CHECK = "payment.check";
    static final String NEW = "notice.new";
    static final String REMINDER = "notice.reminder";

    private final ApplicationEventPublisher events;
    private final @Nullable RabbitOrders rabbit;

    /**
     * 构造只使用本地事件的通知服务。
     * @param events 本地事件发布器
     */
    public OrderMessages(ApplicationEventPublisher events) {
        this(events, null);
    }

    /**
     * 消息发送器由包内配置装配，未启用 RabbitMQ 时使用本地事件。
     * @param events 本地事件发布器
     * @param rabbit 启用 RabbitMQ 时提供的订单发送器
     */
    @Autowired
    OrderMessages(ApplicationEventPublisher events, @Nullable RabbitOrders rabbit) {
        this.events = events;
        this.rabbit = rabbit;
    }

    /**
     * 下单时间决定截止点，补发不能重新获得完整的支付窗口。
     */
    public void created(Orders order) {
        if (rabbit == null) return;
        rabbit.save(order.getId(), DELAY,
                order.getOrderTime().atZone(ZoneId.of("Asia/Shanghai")).toInstant());
    }

    /**
     * 消息只携带订单标识，消费时从数据库重建通知内容。
     */
    public void notifyMerchant(OrderNotice notice) {
        if (rabbit != null) {
            // WebSocket 催单类型为 2，和通知表中的类型编码不同。
            String route = switch (notice.type()) {
                case 1 -> NEW;
                case 2 -> REMINDER;
                default -> throw new IllegalArgumentException("未知通知类型");
            };
            rabbit.save(Long.valueOf(notice.orderId()), route, Instant.now());
        } else {
            events.publishEvent(notice);
        }
    }

    /**
     * 仅在两级开关均开启时注册，写入失败时由原业务事务一起回滚。
     */
    record RabbitOrders(OutboxService outbox) {
        void save(Long id, String route, Instant time) {
            String uuid = UUID.randomUUID().toString();
            var message = new MessageEnvelope(uuid, uuid, route, "ORDER", id.toString(), 0, 1, time, Map.of());
            outbox.save(message, MessageEnvelope.Destination.RABBITMQ, EXCHANGE, route);
        }
    }
}
