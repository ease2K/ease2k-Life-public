package com.ease2k.life.review.handler;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.review.constant.SystemMessageConstant;
import com.ease2k.life.review.dto.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 运行时异常兜底处理器，具体业务异常由对应处理器优先处理
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice(basePackages = {ControllerPackages.REVIEW, ControllerPackages.SERVER_REVIEW})
public class GlobalExceptionHandler {

    /**
     * 记录运行时异常并返回统一错误提示
     * @param e 运行时异常
     * @return 失败响应
     */
    @ExceptionHandler(RuntimeException.class)
    public Result handleRuntimeException(RuntimeException e) {
        log.error(e.toString(), e);
        return Result.fail(SystemMessageConstant.SERVER_ERROR);
    }
}
