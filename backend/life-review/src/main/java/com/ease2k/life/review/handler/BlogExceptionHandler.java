package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.exception.BlogException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 探店笔记异常处理器
 */
@Order(0)
@RestControllerAdvice
public class BlogExceptionHandler {

    /**
     * 返回探店笔记业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(BlogException.class)
    public Result handleBlogException(BlogException e) {
        return Result.fail(e.getMessage());
    }
}
