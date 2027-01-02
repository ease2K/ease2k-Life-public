package com.ease2k.life.takeout.service.impl;

import org.springframework.beans.factory.annotation.Autowired;
import com.ease2k.life.takeout.service.OrderStock;
import com.ease2k.life.takeout.exception.CouponException;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.dto.OrdersPageQueryDTO;
import com.ease2k.life.takeout.dto.OrdersSubmitDTO;
import com.ease2k.life.takeout.entity.Notification;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.exception.OrderDeliveryException;
import com.ease2k.life.takeout.exception.OrderBusinessException;
import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.service.NotificationService;
import com.ease2k.life.takeout.service.OrderQueryService;
import com.ease2k.life.takeout.service.OrderReminderService;
import com.ease2k.life.takeout.service.OrderService;
import com.ease2k.life.takeout.vo.OrderStatisticsVO;
import com.ease2k.life.takeout.vo.OrderQuoteVO;
import com.ease2k.life.takeout.vo.OrderSubmitVO;
import com.ease2k.life.takeout.vo.OrderVO;
import com.ease2k.life.takeout.messaging.OrderMessages;
import com.ease2k.life.takeout.messaging.OrderEventService;
import com.ease2k.life.takeout.websocket.OrderNotice;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 负责订单创建、支付及状态流转，对外保留统一订单接口。
 */
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final long IMMEDIATE_ORDER_TIMEOUT_MINUTES = 90;
    private static final long RESERVED_ORDER_TIMEOUT_MINUTES = 60;

    // 独立外卖没有门店库存表，沿用原有下单流程。
    @Autowired(required = false)
    private OrderStock stock;

    private final OrderMapper orderMapper;
    private final OrderMessages orderMessages;
    private final OrderEventService orderEventService;
    private final NotificationService notificationService;
    private final OrderQueryService queryService;
    private final OrderReminderService reminderService;
    private final OrderCheckoutService checkoutService;
    private final OrderFulfillmentService fulfillmentService;

    /**
     * 联合部署复用 Life 门店规则，独立外卖按原固定费用试算。
     * @param request 地址及配送选项
     * @return 服务端费用和当前购物袋确认标识
     * @throws OrderBusinessException 地址或购物袋无效
     * @throws CouponException 独立外卖收到不可用券
     * @throws OrderDeliveryException 配送方式无效或预约时间已过
     */
    @Override
    @Transactional(readOnly = true)
    public OrderQuoteVO quoteOrder(OrdersSubmitDTO request) {
        return checkoutService.quoteOrder(request);
    }

    /**
     * 按当前菜单计价，锁券、扣库存与订单同事务提交。
     * @param ordersSubmitDTO 包含地址和可选券编号的下单信息
     * @return 订单号和应付金额
     * @throws CouponException 选中的券不可使用
     * @throws OrderDeliveryException 配送方式无效或预约时间不晚于下单时间
     */
    @Override
    @Transactional
    public OrderSubmitVO submitOrder(OrdersSubmitDTO ordersSubmitDTO) {
        return checkoutService.submitOrder(ordersSubmitDTO);
    }

    /**
     * 模拟支付
     * @param orderNumber 订单号
     * @throws OrderBusinessException 支付订单不存在、状态无效或已超时
     */
    @Override
    @Transactional
    public void simulatePayment(String orderNumber) {
        Long userId = BaseContext.requireCurrentId();
        if (!StringUtils.hasText(orderNumber)) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }

        Orders order = orderMapper.findForPayment(orderNumber, userId);
        if (order == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }
        if (Orders.PAID.equals(order.getPayStatus())
                && Orders.SIMULATED_PAYMENT.equals(order.getPayMethod())
                && !Orders.CANCELLED.equals(order.getStatus())) {
            return;
        }
        if (!OrderTransition.PAY.accepts(order)
                || order.getOrderTime() == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }

        LocalDateTime checkoutTime = LocalDateTime.now(BUSINESS_ZONE);
        if (!checkoutTime.isBefore(order.getOrderTime().plus(OrderMessages.PAYMENT_WINDOW))) {
            throw new OrderBusinessException(MessageConstant.ORDER_PAYMENT_EXPIRED);
        }

        order.setStatus(OrderTransition.PAY.to);
        order.setPayStatus(Orders.PAID);
        order.setPayMethod(Orders.SIMULATED_PAYMENT);
        order.setCheckoutTime(checkoutTime);
        orderMapper.updatePayment(order);
        orderEventService.record(order, "ORDER_PAID", Orders.PENDING_PAYMENT, checkoutTime);
        OrderNotice notice = OrderNotice.newOrder(order, orderNumber);
        notificationService.record(Notification.NEW_ORDER, order.getId(), notice.content(), checkoutTime);
        // 在支付或催单事务中写入任务，关闭 RabbitMQ 时保留本地通知。
        orderMessages.notifyMerchant(notice);
    }

    /**
     * 查询当前用户的历史订单。
     * @param page 页码
     * @param pageSize 每页条数
     * @param status 可选订单状态
     * @return 顾客订单分页
     */
    @Override
    public PageResult historyOrders(int page, int pageSize, Integer status) {
        return queryService.historyOrders(page, pageSize, status);
    }

    /**
     * 按管理端筛选条件查询订单。
     * @param query 本店筛选条件
     * @return 管理端订单分页
     */
    @Override
    public PageResult adminOrderSearch(OrdersPageQueryDTO query) {
        return queryService.adminOrderSearch(query);
    }

    /**
     * 查询管理端待处理订单统计。
     * @return 各状态订单数
     */
    @Override
    public OrderStatisticsVO adminOrderStatistics() {
        return queryService.adminOrderStatistics();
    }

    /**
     * 查询当前用户的订单详情。
     * @param id 订单编号
     * @return 本人订单明细
     */
    @Override
    public OrderVO orderDetail(Long id) {
        return queryService.orderDetail(id);
    }

    /**
     * 查询管理端订单详情。
     * @param id 订单编号
     * @return 本店订单明细
     */
    @Override
    public OrderVO adminOrderDetail(Long id) {
        return queryService.adminOrderDetail(id);
    }

    /**
     * 由催单服务统一处理行锁、限频与回滚补偿。
     * @param id 订单编号
     */
    @Override
    public void remindOrder(Long id) {
        reminderService.remindOrder(id);
    }

    /**
     * 自动完成超过配送时限的订单
     * @return 本轮完成数量
     */
    @Override
    @Transactional
    public int completeOverdueDeliveryOrders() {
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        LocalDateTime immediateCutoff = now.minusMinutes(IMMEDIATE_ORDER_TIMEOUT_MINUTES);
        LocalDateTime reservationCutoff = now.minusMinutes(RESERVED_ORDER_TIMEOUT_MINUTES);
        // 无需发布事件时保留单条批量更新，避免逐单读写。
        if (!orderEventService.enabled()) {
            return orderMapper.completeOverdueDeliveryOrders(now, immediateCutoff, reservationCutoff);
        }
        int completed = 0;
        List<Orders> overdue;
        do {
            overdue = orderMapper.findOverdueDeliveryOrders(immediateCutoff, reservationCutoff, 100);
            for (Orders order : overdue) {
                if (orderMapper.completeOverdueDeliveryOrder(order.getId(), now, immediateCutoff,
                        reservationCutoff) == 1) {
                    order.setStatus(Orders.COMPLETED);
                    order.setDeliveryTime(now);
                    orderEventService.record(order, "ORDER_COMPLETED", Orders.DELIVERY_IN_PROGRESS, now);
                    completed++;
                }
            }
        } while (overdue.size() == 100);
        return completed;
    }

    /**
     * 行锁保证 Rabbit 超时消费者与补偿扫描只会有一方完成取消。
     * @return 本轮取消数量
     */
    @Override
    @Transactional
    public int cancelOverdueUnpaidOrders() {
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        LocalDateTime cutoff = now.minus(OrderMessages.PAYMENT_WINDOW);
        boolean events = orderEventService.enabled();
        if (!events && stock == null) return orderMapper.cancelUnpaidOrders(cutoff, now);
        // 只更新已锁定的订单，避免批量 SQL 额外命中新到期或被跳过的记录。
        var overdue = orderMapper.findOverdueUnpaidOrders(cutoff, TIMEOUT_BATCH_SIZE);
        if (overdue.isEmpty()) return 0;
        if (stock != null) {
            if (overdue.size() == 1) stock.lockForReturn(overdue.getFirst().getId());
            else stock.lockForReturn(overdue.stream().map(Orders::getId).toList());
        }
        int cancelled = 0;
        for (Orders order : overdue) {
            if (orderMapper.cancelUnpaidOrder(order.getId(), cutoff, now) != 1) continue;
            cancelled++;
            if (events) {
                order.setStatus(Orders.CANCELLED);
                order.setCancelReason("订单超时自动取消");
                order.setCancelTime(now);
                orderEventService.record(order, "ORDER_CANCELLED", Orders.PENDING_PAYMENT, now);
            }
        }
        return cancelled;
    }

    /**
     * 管理端接单，将已支付且待接单的订单转为待派送。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或尚未付款等状态不允许接单
     */
    @Override
    @Transactional
    public void adminConfirmOrder(Long id) {
        fulfillmentService.adminConfirmOrder(id);
    }

    /**
     * 管理端派送订单，将已接单的订单转为派送中。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或不可派送
     */
    @Override
    @Transactional
    public void adminDeliverOrder(Long id) {
        fulfillmentService.adminDeliverOrder(id);
    }

    /**
     * 管理端完成订单，将派送中的订单转为已完成。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或不可完成
     */
    @Override
    @Transactional
    public void adminCompleteOrder(Long id) {
        fulfillmentService.adminCompleteOrder(id);
    }

    /**
     * 管理端拒绝待接单订单，已支付的模拟订单同时退款。
     * @param id 订单主键
     * @param rejectionReason 拒单原因
     * @throws OrderBusinessException 原因无效、订单不可拒绝或渠道不支持退款
     */
    @Override
    @Transactional
    public void adminRejectOrder(Long id, String rejectionReason) {
        fulfillmentService.adminRejectOrder(id, rejectionReason);
    }

    /**
     * 商家可取消未支付、已接单或派送中的订单。
     * @param id 订单主键
     * @param cancelReason 取消原因
     * @throws OrderBusinessException 原因无效、订单不可取消或渠道不支持退款
     */
    @Override
    @Transactional
    public void adminCancelOrder(Long id, String cancelReason) {
        fulfillmentService.adminCancelOrder(id, cancelReason);
    }

    /**
     * 取消订单
     * @param id 订单主键
     * @throws OrderBusinessException 订单不属于顾客或当前状态不可取消
     */
    @Override
    @Transactional
    public void cancelOrder(Long id) {
        Orders order = queryService.requireOrder(id, BaseContext.requireCurrentId(), true);
        if (Orders.CANCELLED.equals(order.getStatus())) {
            return;
        }
        // 退款会修改支付状态，先保存取消前的订单状态。
        Integer previousStatus = order.getStatus();

        if (OrderTransition.CANCEL_WAITING.accepts(order)
                && Orders.SIMULATED_PAYMENT.equals(order.getPayMethod())) {
            order.setPayStatus(Orders.REFUND);
        } else if (!OrderTransition.CANCEL_UNPAID.accepts(order)) {
            throw new OrderBusinessException(MessageConstant.ORDER_USER_CANCEL_NOT_ALLOWED);
        }

        // 与下单保持相同的库存锁序，再触发回补。
        if (stock != null) stock.lockForReturn(order.getId());
        order.setStatus(Orders.CANCELLED);
        order.setCancelReason("用户取消");
        order.setCancelTime(LocalDateTime.now(BUSINESS_ZONE));
        orderMapper.updateCancellation(order);
        orderEventService.record(order, "ORDER_CANCELLED", previousStatus, order.getCancelTime());
    }

    /**
     * 按当前菜单校验历史商品并重新加入购物车
     * @param id 订单 ID
     * @throws OrderBusinessException 原订单不可用或商品无法复购
     */
    @Override
    @Transactional
    public void repeatOrder(Long id) {
        checkoutService.repeatOrder(id);
    }
}
