package com.ease2k.life.common.exception;

/**
 * 标记可预期的业务拒绝，由各端的具体异常处理器决定响应格式。
 */
public abstract class BusinessException extends RuntimeException {
    /**
     * 保留外卖旧异常的无参构造语义。
     */
    protected BusinessException() {
    }

    /**
     * 使用业务模块定义的提示。
     * @param message 业务提示
     */
    protected BusinessException(String message) {
        super(message);
    }

    /**
     * 保留原始异常，不能将底层异常内容直接展示给用户。
     * @param message 业务提示
     * @param cause 原始异常
     */
    protected BusinessException(String message, Throwable cause) {
        super(message, cause);
    }
}
