package com.ease2k.life.marketing.exception;

import com.ease2k.life.common.exception.BusinessException;

/**
 * 营销活动操作被拒绝的原因。
 */
public class CampaignException extends BusinessException {
    /**
     * 返回可向查询人展示的提示。
     * @param message 对应的业务常量
     */
    public CampaignException(String message) {
        super(message);
    }
}
