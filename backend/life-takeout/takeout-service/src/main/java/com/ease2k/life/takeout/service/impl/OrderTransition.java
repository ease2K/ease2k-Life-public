package com.ease2k.life.takeout.service.impl;

import com.ease2k.life.takeout.entity.Orders;

import static com.ease2k.life.takeout.entity.Orders.*;

/**
 * 履约状态与支付状态共同决定可执行动作。支付渠道和超时时间由业务入口额外核验。
 */
enum OrderTransition {
    PAY(PENDING_PAYMENT, UN_PAID, TO_BE_CONFIRMED),
    CONFIRM(TO_BE_CONFIRMED, PAID, CONFIRMED),
    DISPATCH(CONFIRMED, PAID, DELIVERY_IN_PROGRESS),
    COMPLETE(DELIVERY_IN_PROGRESS, PAID, COMPLETED),
    CANCEL_UNPAID(PENDING_PAYMENT, UN_PAID, CANCELLED),
    CANCEL_WAITING(TO_BE_CONFIRMED, PAID, CANCELLED),
    CANCEL_CONFIRMED(CONFIRMED, PAID, CANCELLED),
    CANCEL_DELIVERY(DELIVERY_IN_PROGRESS, PAID, CANCELLED);

    final Integer from;
    final Integer payment;
    final Integer to;

    /**
     * 定义单步迁移，终态没有后续履约动作。
     * @param from 原履约状态
     * @param payment 必需的支付状态
     * @param to 目标履约状态
     */
    OrderTransition(Integer from, Integer payment, Integer to) {
        this.from = from;
        this.payment = payment;
        this.to = to;
    }

    /**
     * 判断当前订单是否允许该动作，不替代数据库行锁或条件更新。
     * @param order 待核实的订单
     * @return 是否符合迁移前置条件
     */
    boolean accepts(Orders order) {
        return from.equals(order.getStatus()) && payment.equals(order.getPayStatus());
    }
}
