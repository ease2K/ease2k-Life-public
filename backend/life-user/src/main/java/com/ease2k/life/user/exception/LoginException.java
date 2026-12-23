package com.ease2k.life.user.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 登录参数异常
 */
public class LoginException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public LoginException(String message) {
        super(message);
    }
}
