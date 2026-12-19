package com.ease2k.review.exception;

/**
 * 商铺业务异常
 */
public class ShopException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public ShopException(String message) {
        super(message);
    }
}
