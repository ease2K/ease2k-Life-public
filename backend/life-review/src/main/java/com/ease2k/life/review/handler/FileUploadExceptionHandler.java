package com.ease2k.life.review.handler;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.exception.FileUploadException;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 文件上传异常处理器
 */
@Order(0)
@RestControllerAdvice
public class FileUploadExceptionHandler {

    /**
     * 返回文件上传业务异常的预设提示
     * @param e 业务异常
     * @return 包含业务提示的失败响应
     */
    @ExceptionHandler(FileUploadException.class)
    public Result handleFileUploadException(FileUploadException e) {
        return Result.fail(e.getMessage());
    }
}
