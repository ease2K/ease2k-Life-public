package com.ease2k.life.merchant.constant;

/**
 * 商户申请与审核提示，避免透露其他申请人的信息。
 */
public interface OnboardingMessageConstant {
    String INVALID = "请填写联系人、11 位手机号及 300 字以内的经营说明";
    String OWNER_ONLY = "该店铺已有认证商家，请由商家本人登录申请外卖";
    String SHOP = "商铺资料不完整或外卖已开通，无法申请";
    String DUPLICATE = "你在该店已有待审核的申请";
    String QUERY = "请检查申请状态及分页参数";
    String DECISION = "请选择审核结果并填写 300 字以内的审核意见";
    String CHANGED = "申请已处理或门店已开通，请刷新列表";
    String SNAPSHOT = "商铺名称或地址已变化，请驳回后重新申请";
}
