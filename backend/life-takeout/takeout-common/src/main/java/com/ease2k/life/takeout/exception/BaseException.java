package com.ease2k.life.takeout.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 业务异常
 */
public class BaseException extends BusinessException {

    /**
     * 兼容旧异常子类的默认构造。
     */
    public BaseException() {
    }

    /**
     * 由外卖异常处理器返回业务提示。
     * @param msg 业务提示
     */
    public BaseException(String msg) {
        super(msg);
    }

}
