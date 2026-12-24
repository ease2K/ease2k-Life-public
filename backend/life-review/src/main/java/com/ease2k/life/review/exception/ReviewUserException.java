package com.ease2k.life.review.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 点评用户筛选条件无效。
 */
public class ReviewUserException extends BusinessException {
    /**
     * 携带平台可读的用户查询错误。
     * @param message 用户查询提示
     */
    public ReviewUserException(String message) {
        super(message);
    }
}
