package com.ease2k.review.exception;

/**
 * 商铺检索与推荐业务异常
 */
public class ShopDiscoveryException extends BaseException {

    /**
     * 使用统一的业务提示构造异常
     * @param message 业务提示
     */
    public ShopDiscoveryException(String message) {
        super(message);
    }
}
