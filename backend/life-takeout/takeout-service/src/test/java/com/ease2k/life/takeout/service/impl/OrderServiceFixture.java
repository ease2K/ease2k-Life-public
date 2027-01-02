package com.ease2k.life.takeout.service.impl;

import com.ease2k.life.takeout.mapper.AddressBookMapper;
import com.ease2k.life.takeout.mapper.OrderDetailMapper;
import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.mapper.ShoppingCartMapper;
import com.ease2k.life.takeout.service.NotificationService;
import com.ease2k.life.takeout.service.OrderPricingService;
import com.ease2k.life.takeout.service.OrderQueryService;
import com.ease2k.life.takeout.service.OrderReminderService;
import com.ease2k.life.takeout.messaging.OrderMessages;
import com.ease2k.life.takeout.messaging.OrderEventService;

/**
 * 不启动 Spring 的测试也使用实际结算和履约组件，沿用各场景提供的模拟依赖。
 */
public final class OrderServiceFixture {
    /**
     * 仅供测试装配。
     */
    private OrderServiceFixture() {}

    /**
     * 构造订单服务，未参与当前场景的依赖可为空。
     * @param orders 订单数据
     * @param details 明细数据
     * @param addresses 地址数据
     * @param carts 购物车数据
     * @param messages 订单消息
     * @param events 订单事件
     * @param notifications 通知服务
     * @param pricing 菜单计价
     * @param queries 订单查询
     * @param reminders 催单服务
     * @return 组装后的订单服务
     */
    public static OrderServiceImpl create(OrderMapper orders, OrderDetailMapper details,
                                          AddressBookMapper addresses, ShoppingCartMapper carts,
                                          OrderMessages messages, OrderEventService events,
                                          NotificationService notifications, OrderPricingService pricing,
                                          OrderQueryService queries, OrderReminderService reminders) {
        var checkout = new OrderCheckoutService(orders, details, addresses, carts, messages, events, pricing, queries);
        var fulfillment = new OrderFulfillmentService(orders, events);
        return new OrderServiceImpl(orders, messages, events, notifications, queries, reminders, checkout, fulfillment);
    }
}
