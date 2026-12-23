package com.ease2k.life.server.exception;

import com.ease2k.life.takeout.exception.BaseException;

/**
 * 订单售后退款未通过业务校验。
 */
public class OrderRefundException extends BaseException {
    /**
     * 传递可公开的业务提示。
     * @param message 失败原因
     */
    public OrderRefundException(String message) {
        super(message);
    }
}
