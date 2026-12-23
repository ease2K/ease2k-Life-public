package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.exception.UserException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 用户异常处理器
 */
@Order(0)
@RestControllerAdvice
public class UserExceptionHandler {

    /**
     * 返回用户业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(UserException.class)
    public Result handleUserException(UserException e) {
        return Result.fail(e.getMessage());
    }
}
