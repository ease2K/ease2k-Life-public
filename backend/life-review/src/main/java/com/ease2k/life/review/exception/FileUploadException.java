package com.ease2k.life.review.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 图片上传及文件名异常
 */
public class FileUploadException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public FileUploadException(String message) {
        super(message);
    }

    /**
     * 保留原始异常，便于追踪失败原因
     * @param message 业务提示
     * @param cause 原始异常
     */
    public FileUploadException(String message, Throwable cause) {
        super(message, cause);
    }
}
