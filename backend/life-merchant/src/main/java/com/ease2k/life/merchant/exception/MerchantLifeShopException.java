package com.ease2k.life.merchant.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * Life 商户店铺资料操作失败。
 */
public class MerchantLifeShopException extends BaseException {
    /**
     * 以商户端可展示的业务提示构造异常。
     * @param message 商户店铺业务提示
     */
    public MerchantLifeShopException(String message) {
        super(message);
    }
}
