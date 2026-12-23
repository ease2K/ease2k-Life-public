package com.ease2k.life.merchant.constant;

/**
 * 商铺异常提示
 */
public final class ShopMessageConstant {

    /**
     * 禁止实例化常量类
     */
    private ShopMessageConstant() {}

    public static final String INVALID_LOCATION = "请同时提供有效的经度和纬度";
    public static final String INVALID_RANGE = "附近查询范围为 1 至 10000 米，页码为 1 至 100，分类不能为负数";
    public static final String TAKEOUT_CLOSED = "商家休息中，暂时无法点餐";
    public static final String TAKEOUT_STATUS_UNKNOWN = "暂时无法确认营业状态，请稍后重试";
    public static final String TAKEOUT_UNAVAILABLE = "该商铺未开通外卖服务";
    public static final String SHOP_NOT_FOUND = "商铺不存在";
}
