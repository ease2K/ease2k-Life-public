package com.ease2k.life.takeout.handler;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.takeout.exception.PaginationException;
import com.ease2k.life.takeout.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 在外卖全局兜底前返回原有的分页错误响应。
 */
@Order(0)
@RestControllerAdvice(basePackages = {ControllerPackages.TAKEOUT, ControllerPackages.SERVER})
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
