package com.ease2k.handler;

import com.ease2k.exception.PaginationException;
import com.ease2k.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 在外卖全局兜底前返回原有的分页错误响应。
 */
@Order(0)
@RestControllerAdvice(basePackages = "com.ease2k.controller")
public class PaginationExceptionHandler {
    /**
     * 参数错误仍按业务失败处理。
     * @param failure 分页异常
     * @return 外卖失败响应
     */
    @ExceptionHandler
    public Result<Void> handle(PaginationException failure) {
        return Result.error(failure.getMessage());
    }
}
