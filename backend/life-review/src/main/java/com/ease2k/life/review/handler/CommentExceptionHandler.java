package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.exception.CommentException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 笔记评论异常处理器
 */
@Order(0)
@RestControllerAdvice
public class CommentExceptionHandler {

    /**
     * 返回笔记评论业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(CommentException.class)
    public Result handleCommentException(CommentException e) {
        return Result.fail(e.getMessage());
    }
}
