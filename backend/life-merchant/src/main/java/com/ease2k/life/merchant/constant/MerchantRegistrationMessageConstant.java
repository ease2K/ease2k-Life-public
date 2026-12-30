package com.ease2k.life.merchant.constant;

/**
 * 独立商家注册、登录与申请状态提示。
 */
public interface MerchantRegistrationMessageConstant {
    String INVALID = "请检查商家账号、密码格式和联系电话";
    String TAKEN = "商家账号已被使用，请更换账号或直接登录";
    String LOGIN = "商家账号或密码错误";
    String LIMIT = "操作过于频繁，请稍后再试";
    String STATE = "申请状态已变化，请刷新后重试";
    String UNAVAILABLE = "外卖尚未开通、服务已暂停或店长权限不可用，请联系平台";
    String EXPIRED = "商家登录已过期，请重新登录";
    String REQUIRED = "店铺通过审核后才可使用此功能";
}
