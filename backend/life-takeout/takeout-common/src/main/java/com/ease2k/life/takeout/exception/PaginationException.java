package com.ease2k.life.takeout.exception;

/**
 * 外卖列表在启动分页插件之前拒绝非法分页参数。
 */
public class PaginationException extends BaseException {
    /**
     * 保留各列表的原有提示。
     * @param message 分页校验提示
     */
    public PaginationException(String message) {
        super(message);
    }
}
