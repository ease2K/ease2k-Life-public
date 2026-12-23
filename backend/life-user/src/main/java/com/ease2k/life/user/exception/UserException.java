package com.ease2k.life.user.exception;

import com.ease2k.life.common.review.exception.BaseException;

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
