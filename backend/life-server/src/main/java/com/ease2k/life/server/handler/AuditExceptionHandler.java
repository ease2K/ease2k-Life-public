package com.ease2k.life.server.handler;

import com.ease2k.life.merchant.exception.AuditException;
import com.ease2k.life.takeout.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 维持管理端统一的业务失败响应。
 */
@RestControllerAdvice
@Order(0)
public class AuditExceptionHandler {
    /**
     * 提示查询人重新核对操作。
     * @param failure 审计查询异常
     * @return 失败响应
     */
    @ExceptionHandler
    public Result<Void> handle(AuditException failure) {
        return Result.error(failure.getMessage());
    }
}
