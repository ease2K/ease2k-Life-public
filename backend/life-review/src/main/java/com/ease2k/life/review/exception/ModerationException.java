package com.ease2k.life.review.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 审核条件无效或目标已改变。
 */
public class ModerationException extends BusinessException {
    /**
     * 携带平台可读的审核错误。
     * @param message 审核提示
     */
    public ModerationException(String message) {
        super(message);
    }
}
