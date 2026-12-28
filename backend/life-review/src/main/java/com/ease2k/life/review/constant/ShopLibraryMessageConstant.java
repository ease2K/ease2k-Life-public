package com.ease2k.life.review.constant;

/**
 * 收藏与浏览历史异常提示
 */
public final class ShopLibraryMessageConstant {

    /**
     * 禁止实例化常量类
     */
    private ShopLibraryMessageConstant() {}

    public static final String INVALID_PAGE = "页码必须为正整数";
    public static final String SHOP_MISSING = "商铺不存在";
    public static final String USER_MISSING = "账号不存在，请重新登录";
    public static final String GROUP_NAME = "分类名须为 1 至 24 个字符，不能使用“全部”或“未分类”";
    public static final String GROUP_DUPLICATE = "该分类名已存在";
    public static final String GROUP_MISSING = "收藏分类不存在，请刷新后重试";
    public static final String FAVORITE_MISSING = "该商铺已不在收藏中";
}
