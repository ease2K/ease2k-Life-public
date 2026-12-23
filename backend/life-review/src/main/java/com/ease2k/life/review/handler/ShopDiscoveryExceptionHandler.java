package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.exception.ShopDiscoveryException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 商铺检索与推荐异常处理器
 */
@Order(0)
@RestControllerAdvice
public class ShopDiscoveryExceptionHandler {

    /**
     * 返回商铺检索与推荐业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(ShopDiscoveryException.class)
    public Result handleShopDiscoveryException(ShopDiscoveryException e) {
        return Result.fail(e.getMessage());
    }
}
