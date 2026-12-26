package com.ease2k.life.server.handler;

import com.ease2k.life.server.exception.AnalyticsException;
import com.ease2k.life.takeout.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 维持管理端统一的业务失败响应。
 */
@RestControllerAdvice
@Order(0)
public class AnalyticsExceptionHandler {
    /**
     * 提示平台管理员重新核对操作。
     * @param failure 统计查询异常
     * @return 失败响应
     */
    @ExceptionHandler
    public Result<Void> handle(AnalyticsException failure) {
        return Result.error(failure.getMessage());
    }
}
