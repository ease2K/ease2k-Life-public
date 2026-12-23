package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.marketing.exception.VoucherException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 优惠券异常处理器
 */
@Order(0)
@RestControllerAdvice
public class VoucherExceptionHandler {

    /**
     * 返回优惠券业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(VoucherException.class)
    public Result handleVoucherException(VoucherException e) {
        return Result.fail(e.getMessage());
    }
}
