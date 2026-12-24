package com.ease2k.life.marketing.constant;

/**
 * 平台到店券管理提示。
 */
public interface ReviewVoucherMessageConstant {
    String INVALID = "请核对券种、编号和查询条件";
    String TERMS = "请填写有效商铺、标题和使用规则，售价须在零和面值之间";
    String SHOP = "商铺不存在，请重新选择";
    String SALE = "请核对库存和北京时间，结束时间须晚于开始时间和当前时间";
    String STALE = "仅能切换普通券的上架状态，请刷新后重试";
}
