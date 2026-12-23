package com.ease2k.life.server.handler;

import com.ease2k.life.marketing.exception.CampaignException;
import com.ease2k.life.takeout.result.Result;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 维持管理端统一的业务失败响应。
 */
@RestControllerAdvice
@Order(0)
public class CampaignExceptionHandler {
    /**
     * 提示店长核对活动参数和最新状态。
     * @param failure 活动管理异常
     * @return 失败响应
     */
    @ExceptionHandler
    public Result<Void> handle(CampaignException failure) {
        return Result.error(failure.getMessage());
    }
}
