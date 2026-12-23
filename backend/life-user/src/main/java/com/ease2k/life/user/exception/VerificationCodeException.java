package com.ease2k.life.user.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 验证码发送频率及校验异常
 */
public class VerificationCodeException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public VerificationCodeException(String message) {
        super(message);
    }
}
