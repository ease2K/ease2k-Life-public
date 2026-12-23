package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.exception.ShopLibraryException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 收藏与浏览历史异常处理器
 */
@Order(0)
@RestControllerAdvice
public class ShopLibraryExceptionHandler {

    /**
     * 返回收藏与浏览历史业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(ShopLibraryException.class)
    public Result handleShopLibraryException(ShopLibraryException e) {
        return Result.fail(e.getMessage());
    }
}
