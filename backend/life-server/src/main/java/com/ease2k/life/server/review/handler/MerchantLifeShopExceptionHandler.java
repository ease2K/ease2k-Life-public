package com.ease2k.life.server.review.handler;

import com.ease2k.life.merchant.exception.MerchantLifeShopException;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.server.review.controller.MerchantLifeShopController;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Life 商户店铺接口使用点评端业务失败响应格式。
 */
@RestControllerAdvice(assignableTypes = MerchantLifeShopController.class)
public class MerchantLifeShopExceptionHandler {
    /**
     * 返回可向 Life 商户展示的店铺资料错误。
     * @param failure 店铺归属或资料异常
     * @return 点评端失败响应
     */
    @ExceptionHandler
    public Result reject(MerchantLifeShopException failure) {
        return Result.fail(failure.getMessage());
    }

}
