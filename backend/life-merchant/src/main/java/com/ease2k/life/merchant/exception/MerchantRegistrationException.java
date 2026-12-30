package com.ease2k.life.merchant.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 商家注册与登录操作失败。
 */
public class MerchantRegistrationException extends BaseException {
    /**
     * 以商户端可展示的业务提示构造异常。
     * @param message 商家注册业务提示
     */
    public MerchantRegistrationException(String message) {
        super(message);
    }
}
