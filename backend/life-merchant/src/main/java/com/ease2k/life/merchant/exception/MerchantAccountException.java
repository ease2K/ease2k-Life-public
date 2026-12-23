package com.ease2k.life.merchant.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 商户账号管理拒绝的操作。
 */
public class MerchantAccountException extends BusinessException {
    /**
     * 返回可向平台操作员展示的提示。
     * @param message 对应的业务常量
     */
    public MerchantAccountException(String message) {
        super(message);
    }
}
