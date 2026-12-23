package com.ease2k.life.takeout.handler;

import com.ease2k.life.takeout.exception.CouponException;
import com.ease2k.life.takeout.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 维持顾客端统一的业务失败响应。
 */
@RestControllerAdvice
@Order(0)
public class CouponExceptionHandler {
    /**
     * 提示顾客重新核对操作。
     * @param failure 外卖券业务异常
     * @return 失败响应
     */
    @ExceptionHandler
    public Result<Void> handle(CouponException failure) {
        return Result.error(failure.getMessage());
    }
}
