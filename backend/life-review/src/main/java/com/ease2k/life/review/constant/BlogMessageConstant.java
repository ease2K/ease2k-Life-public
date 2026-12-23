package com.ease2k.life.review.constant;

/**
 * 探店笔记业务提示
 */
public final class BlogMessageConstant {
    /**
     * 禁止实例化常量类
     */
    private BlogMessageConstant() {}

    public static final String INVALID_CURSOR = "动态分页参数无效";
    public static final String NOT_FOUND = "未找到这篇笔记";
    public static final String INVALID = "请填写有效的标题、正文并添加 1 至 9 张照片";
    public static final String SHOP_MISSING = "关联商户不存在";
    public static final String SAVE_FAILED = "笔记保存失败，请稍后重试";
}
