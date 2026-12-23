package com.ease2k.life.server;

/**
 * 库存编辑或下单校验失败。
 */
public class StockException extends RuntimeException {
    /**
     * 只返回可公开的业务提示。
     * @param message 错误说明
     */
    public StockException(String message) {
        super(message);
    }
}
