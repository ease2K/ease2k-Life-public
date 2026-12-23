package com.ease2k.life.marketing.constant;

/**
 * 店长管理外卖满减活动时可直接展示的提示。
 */
public final class CampaignMessageConstant {
    public static final String NAME = "请填写 1 至 40 字的活动名称";
    public static final String AMOUNT = "请检查满减金额，优惠须大于零且不能超过门槛";
    public static final String LIMIT = "请设置有效的发放上限，预算须至少够发一张券";
    public static final String TIME = "请检查北京时间，结束时间须晚于开始时间和当前时间";
    public static final String CHANGED = "活动不存在、已过期或状态已变化，请刷新后重试";
    public static final String PAGE = "活动分页参数无效";

    /**
     * 仅提供业务常量。
     */
    private CampaignMessageConstant() {}
}
