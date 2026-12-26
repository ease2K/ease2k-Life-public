package com.ease2k.life.server.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 平台统计拒绝的操作。
 */
public class AnalyticsException extends BusinessException {
    /**
     * 返回可向平台操作员展示的提示。
     * @param message 对应的业务常量
     */
    public AnalyticsException(String message) {
        super(message);
    }
}
