package com.ease2k.life.review.exception;

import com.ease2k.life.common.review.exception.BaseException;

/**
 * 收藏与浏览历史业务异常
 */
public class ShopLibraryException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public ShopLibraryException(String message) {
        super(message);
    }
}
