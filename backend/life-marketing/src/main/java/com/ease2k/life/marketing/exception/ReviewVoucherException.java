package com.ease2k.life.marketing.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 平台到店券管理条件无效。
 */
public class ReviewVoucherException extends BusinessException {
    /**
     * 携带平台可读的到店券管理错误。
     * @param message 到店券管理提示
     */
    public ReviewVoucherException(String message) {
        super(message);
    }
}
