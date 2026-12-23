package com.ease2k.life.merchant.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 入驻申请或审核未满足业务条件。
 */
public class OnboardingException extends BusinessException {
    /**
     * 向对应端返回可公开的业务提示。
     * @param message 入驻消息常量
     */
    public OnboardingException(String message) {
        super(message);
    }
}
