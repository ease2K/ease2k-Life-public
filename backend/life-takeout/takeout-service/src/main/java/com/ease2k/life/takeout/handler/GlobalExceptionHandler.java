package com.ease2k.life.takeout.handler;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.constant.UploadMessageConstant;
import com.ease2k.life.takeout.exception.AdminAccessForbiddenException;
import com.ease2k.life.takeout.exception.BaseException;
import com.ease2k.life.takeout.exception.EmployeeDeletionForbiddenException;
import com.ease2k.life.takeout.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.sql.SQLIntegrityConstraintViolationException;

/**
 * 全局异常处理器，处理项目中抛出的业务异常
 */
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice(basePackages = {ControllerPackages.TAKEOUT, ControllerPackages.SERVER})
@Slf4j
public class GlobalExceptionHandler {

    /**
     * 捕获业务异常
     *
     * @param ex 外卖业务异常
     * @return 保留原业务提示的失败响应
     */
    @ExceptionHandler
    public Result exceptionHandler(BaseException ex) {
        // 业务拒绝由接口反馈，日志仅记录类型，避免带出请求内容。
        log.debug("业务请求未通过：{}", ex.getClass().getSimpleName());
        return Result.error(ex.getMessage());
    }

    /**
     * 返回员工删除限制的处理结果。
     * @param ex 员工删除限制异常
     * @return 外卖失败响应
     */
    @ExceptionHandler
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<Void> exceptionHandler(EmployeeDeletionForbiddenException ex) {
        return Result.error(ex.getMessage());
    }

    /**
     * 返回后台访问限制的处理结果。
     * @param ex 后台访问限制异常
     * @return 外卖失败响应
     */
    @ExceptionHandler
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<Void> exceptionHandler(AdminAccessForbiddenException ex) {
        return Result.error(ex.getMessage());
    }

    /**
     * 返回图片大小超限的处理结果。
     * @param ex 图片大小超限异常
     * @return 外卖失败响应
     */
    @ExceptionHandler
    @ResponseStatus(HttpStatus.CONTENT_TOO_LARGE)
    public Result<Void> exceptionHandler(MaxUploadSizeExceededException ex) {
        return Result.error(UploadMessageConstant.IMAGE_TOO_LARGE);
    }

    /**
     * 使用 Spring 翻译后的重复键异常，不依赖数据库错误文本。
     * @return 重复数据提示
     */
    @ExceptionHandler(DuplicateKeyException.class)
    public Result<Void> duplicateKey() {
        return Result.error(MessageConstant.DATA_ALREADY_EXISTS);
    }

    /**
     * 其他完整性约束错误不回显数据库内容。
     * @return 通用失败提示
     */
    @ExceptionHandler(SQLIntegrityConstraintViolationException.class)
    public Result<Void> integrityViolation() {
        return Result.error(MessageConstant.UNKNOWN_ERROR);
    }

    /**
     * 保留 MVC 客户端错误的状态码和响应头，未知故障只记录类型。
     * @param ex 未被专用处理器捕获的异常
     * @return 不含内部信息的失败响应
     * @throws Exception 交还框架处理的 HTTP 异常
     */
    @ExceptionHandler(Exception.class)
    public Result<Void> unexpected(Exception ex) throws Exception {
        if (ex instanceof HttpMessageNotReadableException || ex instanceof TypeMismatchException
                || ex instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()
                || AnnotatedElementUtils.hasAnnotation(ex.getClass(), ResponseStatus.class)) {
            throw ex;
        }
        log.error("外卖服务异常，类型：{}", ex.getClass().getSimpleName());
        return Result.error(MessageConstant.UNKNOWN_ERROR);
    }
}
