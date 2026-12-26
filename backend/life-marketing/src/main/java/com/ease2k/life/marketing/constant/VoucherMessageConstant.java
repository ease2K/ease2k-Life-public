package com.ease2k.life.marketing.constant;

/**
 * 优惠券与秒杀订单提示
 */
public final class VoucherMessageConstant {
    /**
     * 禁止实例化常量类
     */
    private VoucherMessageConstant() {}

    public static final String DELIVERY_UNAVAILABLE = "外卖券已失效或门店已停用";
    public static final String UNAVAILABLE = "该门店暂不支持购买此券";
    public static final String INVALID = "秒杀券不存在或已下架";
    public static final String BAD_ACTIVITY = "请检查秒杀库存和活动时间";
    public static final String EARLY = "秒杀尚未开始";
    public static final String ENDED = "秒杀已结束";
    public static final String SOLD_OUT = "优惠券已售罄";
    public static final String DUPLICATE = "每人限购一张";
    public static final String NOT_FOUND = "订单不存在或查询已过期";
    public static final String BUSY = "秒杀服务繁忙，请稍后重试";
}
