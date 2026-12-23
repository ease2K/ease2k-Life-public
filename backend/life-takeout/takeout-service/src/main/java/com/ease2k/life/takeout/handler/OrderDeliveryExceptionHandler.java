package com.ease2k.life.takeout.handler;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.takeout.exception.OrderDeliveryException;
import com.ease2k.life.takeout.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 在全局兜底前将配送校验失败转换为外卖业务响应。
 */
@RestControllerAdvice(basePackages = {ControllerPackages.TAKEOUT + ".user", ControllerPackages.SERVER + ".user"})
@Order(0)
public class OrderDeliveryExceptionHandler {
    /**
     * 统一反馈顾客可修正的配送参数错误。
     * @param exception 配送校验异常
     * @return 外卖业务失败响应
     */
    @ExceptionHandler
    public Result<Void> invalid(OrderDeliveryException exception) {
        return Result.error(exception.getMessage());
    }
}
