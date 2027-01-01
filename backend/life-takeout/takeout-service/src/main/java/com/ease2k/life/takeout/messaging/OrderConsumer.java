package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.service.OrderStock;
import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.message.MessageEnvelope;
import com.ease2k.life.takeout.websocket.OrderNotice;
import com.ease2k.life.takeout.websocket.WebSocketServer;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;

import java.util.Objects;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static com.ease2k.life.takeout.messaging.OrderMessages.*;

@Slf4j
@RequiredArgsConstructor
class OrderConsumer implements ChannelAwareMessageListener {
    private final OutboxService outbox;
    private final OrderMapper orders;
    private final WebSocketServer sockets;
    private final OrderEventService orderEvents;
    private final OrderStock stock;

    /**
     * 每次消费独立提交，确认失败交由 Broker 重投，避免在已提交后再次执行业务。
     * @param message 投递的订单消息
     * @param channel 手动确认通道
     * @throws Exception 确认失败或退避被中断
     */
    @Override
    public void onMessage(Message message, Channel channel) throws Exception {
        // 手动确认依赖有效通道，缺失时不能提前执行消费事务。
        Objects.requireNonNull(channel);
        var properties = message.getMessageProperties();
        long tag = properties.getDeliveryTag();
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        String route = properties.getReceivedRoutingKey();
        // 首次立即消费，临时失败分别退避 250 和 500 毫秒，避免反复轮询。
        var retries = java.util.List.of(250L, 500L).iterator();
        while (true) {
            try {
                outbox.consume("ease.order." + route, body, event -> process(route, event));
                break;
            } catch (RuntimeException failure) {
                // 非法格式直接隔离，其他异常最多执行三次。
                if (!retries.hasNext() || failure instanceof IllegalArgumentException
                        || failure instanceof tools.jackson.core.JacksonException) {
                    log.warn("订单任务进入失败队列，路由 {}，异常类型 {}", route, failure.getClass().getSimpleName());
                    channel.basicReject(tag, false);
                    return;
                }
                java.util.concurrent.TimeUnit.MILLISECONDS.sleep(retries.next());
            }
        }
        channel.basicAck(tag, false);
    }

    /**
     * 延迟消息死信转发后路由变为 check，消息体仍保留原来的 delay 类型。
     * @param route 实际路由
     * @param event 已恢复门店的订单消息
     */
    private void process(String route, MessageEnvelope event) {
        String type = CHECK.equals(route) ? DELAY : route;
        if (!"ORDER".equals(event.aggregateType()) || !event.messageType().equals(type)) {
            throw new IllegalArgumentException("订单消息类型不匹配");
        }
        long id = Long.parseLong(event.aggregateId());
        if (CHECK.equals(route)) {
            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
            // 与补偿扫描保持订单行在前、库存行在后的锁序，重复投递不再回补。
            if (stock != null) {
                var row = orders.findByIdForUpdate(id);
                if (row == null || !Orders.PENDING_PAYMENT.equals(row.getStatus())
                        || !Orders.UN_PAID.equals(row.getPayStatus())) return;
                stock.lockForReturn(id);
            }
            // 仅条件更新成功的一方写入取消事件。
            if (orders.cancelUnpaidOrder(id, now.minus(PAYMENT_WINDOW), now) == 1 && orderEvents.enabled()) {
                orderEvents.record(orders.findById(id), "ORDER_CANCELLED", Orders.PENDING_PAYMENT, now);
            }
            return;
        }
        if (!NEW.equals(route) && !REMINDER.equals(route)) {
            throw new IllegalArgumentException("未知订单通知");
        }
        Orders order = orders.findById(id);
        // 断线补发时订单可能已经被接单或取消，保留通知历史但不再响铃。
        if (order != null && Orders.PAID.equals(order.getPayStatus()) && Orders.TO_BE_CONFIRMED.equals(order.getStatus())) {
            sockets.broadcast(NEW.equals(route) ? OrderNotice.newOrder(order, order.getNumber()) : OrderNotice.reminder(order));
        }
    }
}
