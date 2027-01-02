package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.exception.OrderBusinessException;
import com.ease2k.life.takeout.mapper.OrderEventMapper;
import com.ease2k.life.takeout.message.MessageEnvelope;
import com.ease2k.life.takeout.service.OrderEventQueryService;
import com.ease2k.life.takeout.service.OrderQueryService;
import com.ease2k.life.takeout.service.impl.OrderServiceFixture;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.ease2k.life.takeout.service.OrderStock;
import com.ease2k.life.takeout.mapper.OrderMapper;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderEventTest {
    private final MessagingProperties settings = mock(MessagingProperties.class);
    private final OrderQueryService queries = mock(OrderQueryService.class);
    private final OrderEventMapper history = mock(OrderEventMapper.class);

    /**
     * 总开关关闭时不依赖 Outbox，也不注册消费者。
     */
    @Test
    void disabled() {
        new ApplicationContextRunner().withUserConfiguration(MessagingPropertiesConfig.class,
                        MessagingConfig.class, OrderEventService.class, OrderEventConsumers.class)
                .withBean(com.ease2k.life.takeout.mapper.OrderDetailMapper.class, () -> mock(com.ease2k.life.takeout.mapper.OrderDetailMapper.class))
                .withPropertyValues("ease2k.messaging.kafka.enabled=true")
                .run(context -> {
                    context.getBean(OrderEventService.class).record(null, "ORDER_CREATED", null, null);
                    assertTrue(context.getBeansOfType(OrderEventConsumers.class).isEmpty());
                });
    }

    /**
     * 未通过订单归属校验时不能触达时间线。
     */
    @Test
    void ownership() {
        when(settings.accepts(MessageEnvelope.Destination.KAFKA)).thenReturn(true);
        var service = new OrderEventQueryService(settings, queries, history);
        BaseContext.setCurrentId(7L);
        try {
            when(queries.requireOrder(8L, 7L, false)).thenThrow(new OrderBusinessException("订单不存在"));
            assertThrows(OrderBusinessException.class, () -> service.userTimeline(8L));
            verifyNoInteractions(history);
            when(queries.requireOrder(9L, 7L, false)).thenReturn(new Orders());
            service.userTimeline(9L);
            verify(history).listByOrderId(9L);
        } finally {
            BaseContext.removeCurrentId();
        }
    }

    /**
     * 创建没有前置状态，消息只带状态与整数分。
     */
    @Test
    void creation() {
        when(settings.accepts(MessageEnvelope.Destination.KAFKA)).thenReturn(true);
        var outbox = mock(OutboxService.class);
        var order = Orders.builder().id(1L).status(1).payStatus(0).phone("private")
                .amount(new BigDecimal("10.01")).remark("private").build();
        new OrderEventService(settings, outbox, null)
                .record(order, "ORDER_CREATED", null, LocalDateTime.now());
        var event = ArgumentCaptor.forClass(MessageEnvelope.class);
        verify(outbox).save(event.capture(), eq(MessageEnvelope.Destination.KAFKA), eq("order-events"), eq("1"));
        assertEquals(java.util.Map.of("toStatus", 1, "payStatus", 0, "amountFen", 1001L), event.getValue().payload());
    }

    /**
     * 管理端和 Rabbit 超时消费都先锁订单，再锁库存，最后触发回补。
     */
    @Test
    void adminAndDelayedCancellation() {
        var stock = mock(OrderStock.class);
        var orders = mock(OrderMapper.class);
        var events = mock(OrderEventService.class);
        var service = OrderServiceFixture.create(orders, null, null, null, null, events, null, null, queries, null);
        ReflectionTestUtils.setField(ReflectionTestUtils.getField(service, "fulfillmentService"), "stock", stock);
        var row = Orders.builder().id(8L).status(Orders.PENDING_PAYMENT).payStatus(Orders.UN_PAID).build();
        when(orders.findByIdForUpdate(8L)).thenReturn(row);
        service.adminCancelOrder(8L, "缺货");
        var sequence = inOrder(orders, stock);
        sequence.verify(orders).findByIdForUpdate(8L);
        sequence.verify(stock).lockForReturn(8L);
        sequence.verify(orders).updateAdminCancellation(row);

        var consumer = new OrderConsumer(null, orders, null, events, stock);
        when(orders.findByIdForUpdate(9L)).thenReturn(Orders.builder().id(9L)
                .status(Orders.PENDING_PAYMENT).payStatus(Orders.UN_PAID).build());
        var event = new MessageEnvelope("a", "b", OrderMessages.DELAY, "ORDER", "9", 0, 1,
                java.time.Instant.now(), java.util.Map.of());
        ReflectionTestUtils.invokeMethod(consumer, "process", OrderMessages.CHECK, event);
        sequence.verify(orders).findByIdForUpdate(9L);
        sequence.verify(stock).lockForReturn(9L);
        sequence.verify(orders).cancelUnpaidOrder(eq(9L), any(), any());
    }

    /**
     * 事件开关不影响预锁范围，批内所有库存均在第一笔更新前锁定。
     */
    @Test
    void timeoutCancellation() {
        for (boolean enabled : List.of(true, false)) {
            var stock = mock(OrderStock.class);
            var orders = mock(OrderMapper.class);
            var events = mock(OrderEventService.class);
            when(events.enabled()).thenReturn(enabled);
            var service = OrderServiceFixture.create(orders, null, null, null, null, events, null, null, queries, null);
            ReflectionTestUtils.setField(service, "stock", stock);
            when(orders.findOverdueUnpaidOrders(any(), eq(100))).thenReturn(List.of(
                    Orders.builder().id(5L).build(), Orders.builder().id(6L).build()));
            when(orders.cancelUnpaidOrder(anyLong(), any(), any())).thenReturn(1);
            assertEquals(2, service.cancelOverdueUnpaidOrders());
            var sequence = inOrder(orders, stock);
            sequence.verify(orders).findOverdueUnpaidOrders(any(), eq(100));
            sequence.verify(stock).lockForReturn(List.of(5L, 6L));
            sequence.verify(orders).cancelUnpaidOrder(eq(5L), any(), any());
            sequence.verify(orders).cancelUnpaidOrder(eq(6L), any(), any());
            verify(orders, never()).cancelUnpaidOrders(any(), any());
            verify(events, times(enabled ? 2 : 0)).record(any(), eq("ORDER_CANCELLED"), any(), any());
        }
    }

    /**
     * 再来一单即使运行于 UTC JVM 也应按上海时间记录购物袋创建时间。
     */
    @Test
    void repeatInBusinessZone() {
        var details = mock(com.ease2k.life.takeout.mapper.OrderDetailMapper.class);
        var carts = mock(com.ease2k.life.takeout.mapper.ShoppingCartMapper.class);
        var pricing = mock(com.ease2k.life.takeout.service.OrderPricingService.class);
        var service = OrderServiceFixture.create(null, details, null, carts, null, null, null, pricing, queries, null);
        when(queries.requireOrder(8L, 7L, false)).thenReturn(Orders.builder().id(8L).build());
        when(details.listByOrderIds(List.of(8L))).thenReturn(List.of(new com.ease2k.life.takeout.entity.OrderDetail()));
        var zone = java.time.ZoneId.of("Asia/Shanghai");
        var before = LocalDateTime.now(zone);
        BaseContext.setCurrentId(7L);
        try {
            service.repeatOrder(8L);
            var after = LocalDateTime.now(zone);
            verify(carts).insertBatch(argThat(items -> !items.getFirst().getCreateTime().isBefore(before)
                    && !items.getFirst().getCreateTime().isAfter(after)));
        } finally {
            BaseContext.removeCurrentId();
        }
    }

    /**
     * 顾客退款后重复取消只记录一次，保留原订单状态。
     */
    @Test
    void refund() {
        var events = mock(OrderEventService.class);
        var orders = mock(com.ease2k.life.takeout.mapper.OrderMapper.class);
        var service = OrderServiceFixture.create(orders, null, null, null, null, events, null, null, queries, null);
        var stock = mock(OrderStock.class);
        ReflectionTestUtils.setField(service, "stock", stock);
        var row = Orders.builder().id(8L).status(2).payStatus(1).payMethod(Orders.SIMULATED_PAYMENT).build();
        when(queries.requireOrder(8L, 7L, true)).thenReturn(row);
        BaseContext.setCurrentId(7L);
        try {
            service.cancelOrder(8L);
            service.cancelOrder(8L);
            var sequence = inOrder(orders, stock);
            sequence.verify(stock).lockForReturn(8L);
            sequence.verify(orders).updateCancellation(row);
            verifyNoMoreInteractions(stock);
            assertEquals(Orders.REFUND, row.getPayStatus());
            verify(events).record(row, "ORDER_CANCELLED", Orders.TO_BE_CONFIRMED, row.getCancelTime());
        } finally {
            BaseContext.removeCurrentId();
        }
    }
}
