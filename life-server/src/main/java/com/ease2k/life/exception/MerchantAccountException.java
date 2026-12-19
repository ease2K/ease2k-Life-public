package com.ease2k.life.exception;

import com.ease2k.exception.BaseException;

/**
 * 商户账号管理拒绝的操作。
 */
public class MerchantAccountException extends BaseException {
    /**
     * 返回可向平台操作员展示的提示。
     * @param message 对应的业务常量
     */
    public MerchantAccountException(String message) {
        super(message);
    }
}
