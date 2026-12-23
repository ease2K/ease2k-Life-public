package com.ease2k.life.takeout.exception;

/**
 * 配送参数无法用于履约时拒绝创建订单。
 */
public class OrderDeliveryException extends OrderBusinessException {
    /**
     * 保留原有订单业务异常契约。
     * @param message 可向顾客展示的配送提示
     */
    public OrderDeliveryException(String message) {
        super(message);
    }
}
