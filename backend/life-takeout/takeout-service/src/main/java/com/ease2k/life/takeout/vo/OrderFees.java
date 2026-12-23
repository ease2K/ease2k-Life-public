package com.ease2k.life.takeout.vo;

/**
 * 试算与历史订单共用的金额明细，均以分计。
 * @param subtotal 商品小计
 * @param delivery 配送费
 * @param packing 打包费合计
 * @param discount 实际优惠
 * @param total 应付金额
 */
public record OrderFees(long subtotal, long delivery, long packing, long discount, long total) {}
