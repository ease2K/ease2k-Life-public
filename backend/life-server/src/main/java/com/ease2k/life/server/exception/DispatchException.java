package com.ease2k.life.server.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 配送任务未满足业务条件。
 */
public class DispatchException extends BusinessException {
    /**
     * 向对应端返回可公开的业务提示。
     * @param message 派单消息常量
     */
    public DispatchException(String message) {
        super(message);
    }
}
