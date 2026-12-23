package com.ease2k.life.handler;

import com.ease2k.controller.admin.DispatchController;
import com.ease2k.life.exception.DispatchException;
import com.ease2k.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 仅处理骑手派单异常，保留原有响应格式。
 */
@Order(0)
@RestControllerAdvice(assignableTypes = {DispatchController.class, com.ease2k.controller.user.DeliveryProgressController.class})
public class DispatchExceptionHandler {
    /**
     * 返回预设业务提示。
     * @param failure 派单异常
     * @return 业务失败响应
     */
    @ExceptionHandler
    public Result<Void> handle(DispatchException failure) {
        return Result.error(failure.getMessage());
    }
}
