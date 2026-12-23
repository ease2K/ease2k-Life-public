package com.ease2k.life.server;

/**
 * 库存业务提示。
 */
public interface StockMessageConstant {
    String INVALID = "请填写有效库存，-1 表示不限量";
    String CHANGED = "商品或库存已变化，请刷新后重试";
    String SHORTAGE = "库存不足，请重新核对购物袋";
}
