package com.ease2k.review.exception;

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
