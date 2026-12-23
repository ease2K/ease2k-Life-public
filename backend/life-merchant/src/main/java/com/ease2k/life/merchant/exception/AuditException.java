package com.ease2k.life.merchant.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 审计查询被拒绝的原因。
 */
public class AuditException extends BusinessException {
    /**
     * 返回可向查询人展示的提示。
     * @param message 对应的业务常量
     */
    public AuditException(String message) {
        super(message);
    }
}
