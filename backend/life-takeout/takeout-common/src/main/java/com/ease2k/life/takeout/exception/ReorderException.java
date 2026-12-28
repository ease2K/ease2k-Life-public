package com.ease2k.life.takeout.exception;

/**
 * 复购确认失效时保留原购物袋。
 */
public class ReorderException extends OrderBusinessException {
    /**
     * 保留原有订单业务异常契约。
     * @param message 可向顾客展示的复购提示
     */
    public ReorderException(String message) {
        super(message);
    }
}
