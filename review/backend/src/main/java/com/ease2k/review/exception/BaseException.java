package com.ease2k.review.exception;

/**
 * 业务异常基类
 */
public class BaseException extends RuntimeException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public BaseException(String message) {
        super(message);
    }

    /**
     * 保留原始异常，便于追踪失败原因
     * @param message 业务提示
     * @param cause 原始异常
     */
    public BaseException(String message, Throwable cause) {
        super(message, cause);
    }
}
