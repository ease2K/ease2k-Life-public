package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.exception.EmailException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 邮箱异常处理器
 */
@Order(0)
@RestControllerAdvice
public class EmailExceptionHandler {

    /**
     * 返回邮箱业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(EmailException.class)
    public Result handleEmailException(EmailException e) {
        return Result.fail(e.getMessage());
    }
}
