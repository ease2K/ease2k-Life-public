package com.ease2k.life.server.constant;

/**
 * 不区分其他顾客、其他门店与不存在的订单。
 */
public final class OrderReviewMessageConstant {
    public static final String INELIGIBLE = "仅可评价本人已支付且已完成的订单";
    public static final String RATING = "请选择 1 至 5 星";
    public static final String TEXT = "请填写 1 至 300 字的有效内容";
    public static final String DUPLICATE = "这笔订单已经评价，请重新查询";
    public static final String REPLY = "评价不存在或已回复，请刷新列表";
    public static final String PAGE = "评价分页参数无效";

    /**
     * 仅提供常量。
     */
    private OrderReviewMessageConstant() {}
}
