package com.ease2k.life.takeout.service.impl;

import org.springframework.beans.factory.annotation.Autowired;
import com.ease2k.life.takeout.service.OrderStock;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.exception.OrderBusinessException;
import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.messaging.OrderEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;

/**
 * 处理商家接单、履约及退款状态变更，事务统一由订单服务入口开启。
 */
@Service
@RequiredArgsConstructor
class OrderFulfillmentService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int MAX_ADMIN_ORDER_REASON_LENGTH = 255;

    // 独立外卖没有门店库存表，沿用原有下单流程。
    @Autowired(required = false)
    private OrderStock stock;

    private final OrderMapper orderMapper;
    private final OrderEventService orderEventService;

    /**
     * 管理端接单，将已支付且待接单的订单转为待派送。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或尚未付款等状态不允许接单
     */
    void adminConfirmOrder(Long id) {
        validateAdminOrderId(id);
        if (orderMapper.confirmPaidOrder(id) > 0) {
            // 条件更新成功后才读取事件快照，重复接单不发消息。
            if (orderEventService.enabled()) {
                orderEventService.record(orderMapper.findById(id), "ORDER_CONFIRMED", Orders.TO_BE_CONFIRMED,
                        LocalDateTime.now(BUSINESS_ZONE));
            }
            return;
        }

        Orders order = orderMapper.findById(id);
        if (order == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }
        // 同一笔订单已被接单时，重复请求可以直接返回成功。
        if (OrderTransition.CONFIRM.to.equals(order.getStatus()) && Orders.PAID.equals(order.getPayStatus())) {
            return;
        }
        throw new OrderBusinessException(MessageConstant.ORDER_CONFIRM_NOT_ALLOWED);
    }

    /**
     * 管理端派送订单，将已接单的订单转为派送中。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或不可派送
     */
    void adminDeliverOrder(Long id) {
        advancePaidDeliveryOrder(id, OrderTransition.DISPATCH,
                MessageConstant.ORDER_DELIVER_NOT_ALLOWED);
    }

    /**
     * 管理端完成订单，将派送中的订单转为已完成。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或不可完成
     */
    void adminCompleteOrder(Long id) {
        advancePaidDeliveryOrder(id, OrderTransition.COMPLETE,
                MessageConstant.ORDER_COMPLETE_NOT_ALLOWED);
    }

    /**
     * 管理端拒绝待接单订单，已支付的模拟订单同时退款。
     * @param id 订单主键
     * @param rejectionReason 拒单原因
     * @throws OrderBusinessException 原因无效、订单不可拒绝或渠道不支持退款
     */
    void adminRejectOrder(Long id, String rejectionReason) {
        String reason = validateAdminOrderReason(rejectionReason, "拒单");
        Orders order = requireAdminOrderForUpdate(id);
        if (Orders.CANCELLED.equals(order.getStatus()) && StringUtils.hasText(order.getRejectionReason())) {
            return;
        }
        if (!OrderTransition.CANCEL_WAITING.accepts(order)) {
            throw new OrderBusinessException(MessageConstant.ORDER_REJECT_NOT_ALLOWED);
        }
        order.setRejectionReason(reason);
        finishAdminCancellation(order);
        orderEventService.record(order, "ORDER_REJECTED", Orders.TO_BE_CONFIRMED, order.getCancelTime());
    }

    /**
     * 商家可取消未支付、已接单或派送中的订单。
     * @param id 订单主键
     * @param cancelReason 取消原因
     * @throws OrderBusinessException 原因无效、订单不可取消或渠道不支持退款
     */
    void adminCancelOrder(Long id, String cancelReason) {
        String reason = validateAdminOrderReason(cancelReason, "取消");
        Orders order = requireAdminOrderForUpdate(id);
        Integer status = order.getStatus();
        if (Orders.CANCELLED.equals(status)) {
            return;
        }

        if (!OrderTransition.CANCEL_UNPAID.accepts(order) && !OrderTransition.CANCEL_CONFIRMED.accepts(order)
                && !OrderTransition.CANCEL_DELIVERY.accepts(order)) {
            throw new OrderBusinessException(MessageConstant.ORDER_ADMIN_CANCEL_NOT_ALLOWED);
        }
        order.setCancelReason(reason);
        finishAdminCancellation(order);
        orderEventService.record(order, "ORDER_CANCELLED", status, order.getCancelTime());
    }

    /**
     * 商家派送和完成共用行锁，已到达目标状态时不重复发送事件。
     * @param id 订单 ID
     * @param transition 本次履约动作
     * @param errorMessage 错误提示信息
     * @throws OrderBusinessException 订单不存在、未支付或不允许跳转
     */
    private void advancePaidDeliveryOrder(Long id, OrderTransition transition, String errorMessage) {
        Integer nextStatus = transition.to;
        Orders order = requireAdminOrderForUpdate(id);
        if (!Orders.PAID.equals(order.getPayStatus())) {
            throw new OrderBusinessException(errorMessage);
        }
        if (nextStatus.equals(order.getStatus())) {
            return;
        }
        if (!transition.accepts(order)) {
            throw new OrderBusinessException(errorMessage);
        }

        order.setStatus(nextStatus);
        if (Orders.COMPLETED.equals(nextStatus) && order.getDeliveryTime() == null) {
            order.setDeliveryTime(LocalDateTime.now(BUSINESS_ZONE));
        }
        orderMapper.updateAdminDeliveryState(order);
        String eventType = Orders.DELIVERY_IN_PROGRESS.equals(nextStatus)
                ? "ORDER_DELIVERING" : "ORDER_COMPLETED";
        orderEventService.record(order, eventType, transition.from, LocalDateTime.now(BUSINESS_ZONE));
    }

    /**
     * 完成管理端订单取消操作。
     * @param order 订单对象
     */
    private void finishAdminCancellation(Orders order) {
        if (Orders.PAID.equals(order.getPayStatus())) {
            if (!Orders.SIMULATED_PAYMENT.equals(order.getPayMethod())) {
                throw new OrderBusinessException(MessageConstant.ORDER_REFUND_NOT_SUPPORTED);
            }
            order.setPayStatus(Orders.REFUND);
        }

        // 与下单保持相同的库存锁序，再触发回补。
        if (stock != null) stock.lockForReturn(order.getId());
        order.setStatus(Orders.CANCELLED);
        order.setCancelTime(LocalDateTime.now(BUSINESS_ZONE));
        orderMapper.updateAdminCancellation(order);
    }

    /**
     * 获取管理端订单对象，并加锁。
     * @param id 订单 ID
     * @return 订单对象
     */
    private Orders requireAdminOrderForUpdate(Long id) {
        validateAdminOrderId(id);
        Orders order = orderMapper.findByIdForUpdate(id);
        if (order == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }
        return order;
    }

    /**
     * 验证管理端订单 ID。
     * @param id 订单 ID
     */
    private void validateAdminOrderId(Long id) {
        if (id == null || id <= 0) {
            throw new OrderBusinessException(MessageConstant.ORDER_ID_INVALID);
        }
    }

    /**
     * 校验管理端订单操作原因，拒单和取消共用提示模板。
     * @param reason 原因
     * @param action 操作类型（如“拒单”、“取消”）
     * @return 去除首尾空格后的原因
     */
    private String validateAdminOrderReason(String reason, String action) {
        if (!StringUtils.hasText(reason)) {
            throw new OrderBusinessException(MessageConstant.ORDER_REASON_REQUIRED.formatted(action));
        }
        String trimmedReason = reason.strip();
        if (trimmedReason.length() > MAX_ADMIN_ORDER_REASON_LENGTH) {
            throw new OrderBusinessException(String.format(
                    Locale.ROOT, MessageConstant.ORDER_REASON_TOO_LONG, action, MAX_ADMIN_ORDER_REASON_LENGTH));
        }
        return trimmedReason;
    }
}
