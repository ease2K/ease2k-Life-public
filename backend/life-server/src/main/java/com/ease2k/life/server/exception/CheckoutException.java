package com.ease2k.life.server.exception;

import com.ease2k.life.takeout.exception.BaseException;

/**
 * 门店规则或试算条件不满足，提交时回滚当前订单。
 */
public class CheckoutException extends BaseException {
    /**
     * 传递可公开的业务提示。
     * @param message 失败原因
     */
    public CheckoutException(String message) {
        super(message);
    }
}
