package com.ease2k.life.user.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 邮箱格式及邮件服务异常
 */
public class EmailException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public EmailException(String message) {
        super(message);
    }

    /**
     * 保留原始异常，便于追踪失败原因
     * @param message 业务提示
     * @param cause 原始异常
     */
    public EmailException(String message, Throwable cause) {
        super(message, cause);
    }
}
