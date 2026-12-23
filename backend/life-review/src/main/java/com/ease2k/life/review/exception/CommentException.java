package com.ease2k.life.review.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 笔记评论业务异常
 */
public class CommentException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public CommentException(String message) {
        super(message);
    }
}
