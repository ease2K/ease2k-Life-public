package com.ease2k.life.takeout.exception;

/**
 * 外卖用券拒绝的操作。
 */
public class CouponException extends BaseException {
    /**
     * 返回可向顾客展示的提示。
     * @param message 对应的业务常量
     */
    public CouponException(String message) {
        super(message);
    }
}
