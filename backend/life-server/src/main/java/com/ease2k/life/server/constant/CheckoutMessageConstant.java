package com.ease2k.life.server.constant;

/**
 * 经营配置和试算失败时可直接展示的提示。
 */
public final class CheckoutMessageConstant {
    public static final String INVALID = "请检查金额、营业时段和配送区县编码";
    public static final String CONFLICT = "经营配置已更新，请重新加载后再保存";
    public static final String HOURS = "当前或预约时间不在本店营业时段内";
    public static final String AREA = "该地址不在本店配送区域，请更换地址";
    public static final String MINIMUM = "商品金额还差 %s 元起送";
    public static final String CHANGED = "结算信息已变化，请重新核对后提交";

    /**
     * 仅提供常量。
     */
    private CheckoutMessageConstant() {}
}
