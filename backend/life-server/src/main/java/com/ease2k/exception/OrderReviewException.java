package com.ease2k.exception;

/**
 * 订单评价或商家回复未通过业务校验。
 */
public class OrderReviewException extends BaseException {
    /**
     * 传递可公开的业务提示。
     * @param message 失败原因
     */
    public OrderReviewException(String message) {
        super(message);
    }
}
