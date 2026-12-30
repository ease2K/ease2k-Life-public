package com.ease2k.life.merchant.constant;

/**
 * 平台维护点评资料和外卖服务时的业务提示。
 */
public interface PlatformShopMessageConstant {
    String PROFILE = "请检查名称、地址、分类、坐标、营业时间及人均价格";
    String IMAGE = "商铺图片须为站内路径或 HTTPS 地址，多张用英文逗号分隔";
    String STALE = "资料或影响范围已变化，请刷新后重新确认";
    String TYPE = "请核对分类名称和排序值";
    String DUPLICATE_NAME = "该店铺名称已使用或正在审核，请更换名称";
    String DUPLICATE_TYPE = "该分类名称已存在";
    String USED = "该分类仍有关联商铺，请先调整商铺分类";
    String REGION = "请核对原范围和目标城市、商圈";
    String INVALID = "请检查商铺编号、查询条件或服务状态";
    String ACCOUNT = "店长账号须以字母开头，限 4 至 20 位字母、数字或下划线，不能使用 admin";
    String MISSING = "点评商铺不存在或缺少名称、地址";
    String CONFLICT = "商铺已开通或账号已被占用，请刷新后核对";
    String CHANGED = "外卖服务状态已变化，请刷新后重试";
    String ACTIVE_REFUND = "该店仍有待处理的退款或申诉，请处理后再停用";
    String ACTIVE_ORDER = "该店仍有未完成订单，请先处理完订单再停用";
}
