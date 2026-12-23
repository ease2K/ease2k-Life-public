package com.ease2k.life.merchant.exception;

import com.ease2k.life.common.review.exception.BaseException;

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
