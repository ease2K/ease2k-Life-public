package com.ease2k.life.takeout.service;

import java.math.BigDecimal;

/**
 * 由联合部署提供的订单用券能力。
 */
public interface OrderCoupon {
    /**
     * 在下单事务中锁定当前用户的门店券。
     * @param couponId 活动编号
     * @param number 订单号
     * @param subtotal 商品小计，单位元
     * @return 实际抵扣金额，单位元
     */
    BigDecimal reserve(long couponId, String number, BigDecimal subtotal);
}
