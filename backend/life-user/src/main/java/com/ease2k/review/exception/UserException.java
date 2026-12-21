package com.ease2k.review.exception;

/**
 * 用户注册及账号状态异常
 */
public class UserException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public UserException(String message) {
        super(message);
    }
}
