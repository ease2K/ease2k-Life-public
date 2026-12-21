package com.ease2k.review.exception;

/**
 * 优惠券业务异常
 */
public class VoucherException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public VoucherException(String message) {
        super(message);
    }
}
