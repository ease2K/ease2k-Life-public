package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.exception.ReportException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 用户举报异常处理器
 */
@Order(0)
@RestControllerAdvice
public class ReportExceptionHandler {

    /**
     * 返回用户举报业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(ReportException.class)
    public Result handleReportException(ReportException e) {
        return Result.fail(e.getMessage());
    }
}
