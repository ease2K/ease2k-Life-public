package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.message.MessageEnvelope;
import com.ease2k.life.takeout.message.OutboxMessage;

import java.util.HashMap;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 独立外卖沿用原通道，Life 按订单归属恢复消费线程的门店。
 * @param ownership 仅 Life 装配的订单归属校验
 */
public record OrderRouting(Optional<Ownership> ownership) {
    /**
     * 由拥有多店数据源的应用提供归属查询。
     */
    @FunctionalInterface
    public interface Ownership {
        /**
         * 按已提交的订单核验门店，不因事后停用而丢失历史事件。
         * @param shop 门店编号
         * @param order 订单编号
         * @return 订单是否属于该门店
         */
        boolean matches(long shop, long order);
    }

    /**
     * 隔离两个应用的交换机、队列、主题及消费组。
     * @param base 独立外卖使用的名称
     * @return 当前部署的名称
     */
    public String name(String base) {
        return ownership.isPresent() ? "life." + base : base;
    }

    /**
     * 生产端只信任已绑定的门店，编号以十进制字符串传输，避免 JSON 数字精度差异。
     * @param event 原始事件
     * @return 持久化到发件箱的事件
     * @throws IllegalStateException 多店下单未绑定门店
     */
    MessageEnvelope outgoing(MessageEnvelope event) {
        if (ownership.isEmpty()) return event;
        Long shop = MerchantScope.current();
        if (shop == null || shop <= 0) throw new IllegalStateException("订单消息缺少门店上下文");
        var payload = new HashMap<>(event.payload());
        payload.put("merchantId", shop.toString());
        return new MessageEnvelope(event.messageId(), event.eventId(), event.messageType(), event.aggregateType(),
                event.aggregateId(), event.aggregateVersion(), event.schemaVersion(), event.occurredAt(), payload);
    }

    /**
     * 拒绝从旧库复制来的单店待投记录，不能向原外卖通道补发。
     * @param row 领取的投递记录
     * @param event 待发送的事件
     * @throws IllegalArgumentException 目标通道或门店标识不匹配
     */
    void checkDestination(OutboxMessage row, MessageEnvelope event) {
        if (ownership.isEmpty()) return;
        String target = switch (row.getDestinationType()) {
            case RABBITMQ -> OrderMessages.EXCHANGE;
            case KAFKA -> OrderEventService.TOPIC;
        };
        if (!name(target).equals(row.getDestination())) throw new IllegalArgumentException("订单消息通道不匹配");
        merchant(event);
    }

    /**
     * 在业务事务借出连接前绑定门店，异常、重复消费和正常结束均恢复线程状态。
     * @param event 已解析的消息
     * @param action 消费动作
     * @param <T> 消费结果类型
     * @return 消费结果
     * @throws IllegalArgumentException 门店缺失或订单归属不符
     */
    <T> T within(MessageEnvelope event, Supplier<T> action) {
        if (ownership.isEmpty()) return action.get();
        long shop = merchant(event);
        if (!ownership.get().matches(shop, Long.parseLong(event.aggregateId()))) {
            throw new IllegalArgumentException("订单与消息门店不匹配");
        }
        return MerchantScope.within(shop, action);
    }

    /**
     * 不允许缺失、零值或非订单消息回退到默认门店。
     * @param event 订单消息
     * @return 正数门店编号
     * @throws IllegalArgumentException 消息标识不合法
     */
    private long merchant(MessageEnvelope event) {
        if (!"ORDER".equals(event.aggregateType()) || !event.aggregateId().matches("[1-9][0-9]{0,18}")
                || !(event.payload().get("merchantId") instanceof String id) || !id.matches("[1-9][0-9]{0,18}")) {
            throw new IllegalArgumentException("订单消息缺少有效的门店或订单编号");
        }
        return Long.parseLong(id);
    }
}
