package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.marketing.exception.VoucherRefundException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 到店券退款异常处理器
 */
@Order(0)
@RestControllerAdvice
public class VoucherRefundExceptionHandler {

    /**
     * 返回到店券退款业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(VoucherRefundException.class)
    public Result handleVoucherRefundException(VoucherRefundException e) {
        return Result.fail(e.getMessage());
    }
}
