package com.ease2k.life.marketing.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 到店券核销业务异常
 */
public class VoucherVerificationException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public VoucherVerificationException(String message) {
        super(message);
    }
}
