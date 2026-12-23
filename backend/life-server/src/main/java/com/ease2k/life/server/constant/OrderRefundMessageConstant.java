package com.ease2k.life.server.constant;

/**
 * 退款失败不泄露其他门店或顾客的订单状态。
 */
public final class OrderRefundMessageConstant {
    public static final String ORDER = "仅本人已完成的模拟支付订单可申请售后";
    public static final String AMOUNT = "退款金额须大于零且不超过实付金额，最多两位小数";
    public static final String NOTE = "请填写 1 至 300 字的有效说明";
    public static final String CHANGED = "售后状态已变化或无权处理，请刷新后查看";
    public static final String PAGE = "售后分页参数无效";
    public static final String DECISION = "请选择同意退款或拒绝退款";

    /**
     * 仅提供提示常量。
     */
    private OrderRefundMessageConstant() {}
}
