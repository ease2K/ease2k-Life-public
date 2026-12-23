package com.ease2k.life.user.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 密码校验异常
 */
public class PasswordException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public PasswordException(String message) {
        super(message);
    }
}
