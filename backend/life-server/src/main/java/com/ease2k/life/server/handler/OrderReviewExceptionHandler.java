package com.ease2k.life.server.handler;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.server.exception.OrderReviewException;
import com.ease2k.life.takeout.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 保持外卖端业务错误响应，优先于全局兜底。
 */
@Order(0)
@RestControllerAdvice(basePackages = {ControllerPackages.TAKEOUT, ControllerPackages.SERVER})
public class OrderReviewExceptionHandler {
    /**
     * 返回可修正的评价与回复错误。
     * @param error 业务异常
     * @return 外卖失败响应
     */
    @ExceptionHandler
    public Result<Void> reject(OrderReviewException error) {
        return Result.error(error.getMessage());
    }
}
