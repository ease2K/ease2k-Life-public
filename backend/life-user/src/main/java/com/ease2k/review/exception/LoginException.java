package com.ease2k.review.exception;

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
