package com.ease2k.life.server.review.handler;

import com.ease2k.life.server.review.controller.OnboardingController;
import com.ease2k.life.merchant.exception.OnboardingException;
import com.ease2k.life.review.dto.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 仅处理本端入驻异常，保留原有响应格式。
 */
@Order(0)
@RestControllerAdvice(assignableTypes = OnboardingController.class)
public class ReviewOnboardingExceptionHandler {
    /**
     * 返回预设业务提示。
     * @param failure 申请或审核异常
     * @return 业务失败响应
     */
    @ExceptionHandler
    public Result handle(OnboardingException failure) {
        return Result.fail(failure.getMessage());
    }
}
