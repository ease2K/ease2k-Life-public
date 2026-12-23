package com.ease2k.life.takeout.constant;

/**
 * 不同列表沿用原有分页提示，旧常量名继续引用这些值。
 */
public final class PaginationMessageConstant {
    public static final String INVALID = "页码必须大于 0，每页条数必须为 1 至 %s";
    public static final String ORDER_INVALID = "分页参数不正确";
    public static final String NOTIFICATION_INVALID = "页码必须大于 0，每页条数必须为 1 至 100";

    /**
     * 常量类禁止实例化。
     */
    private PaginationMessageConstant() {}
}
