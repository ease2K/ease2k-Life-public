package com.ease2k.life.server.review.handler;

import com.ease2k.life.merchant.exception.MerchantRegistrationException;
import com.ease2k.life.merchant.exception.OnboardingException;
import com.ease2k.life.merchant.exception.PlatformShopException;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.server.review.controller.MerchantRegistrationController;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 独立商家入口统一返回点评格式，优先于平台管理端的异常转换。
 */
@Order(-1)
@RestControllerAdvice(assignableTypes = MerchantRegistrationController.class)
public class MerchantRegistrationExceptionHandler {
    /**
     * 仅展示已定义的注册、目录和外卖申请业务提示。
     * @param failure 业务校验失败
     * @return 失败响应
     */
    @ExceptionHandler({MerchantRegistrationException.class, PlatformShopException.class, OnboardingException.class})
    public Result reject(RuntimeException failure) {
        return Result.fail(failure.getMessage());
    }
}
