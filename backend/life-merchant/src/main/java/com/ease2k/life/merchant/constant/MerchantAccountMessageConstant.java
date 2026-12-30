package com.ease2k.life.merchant.constant;

/**
 * 不向操作人透露其他门店或受保护账号是否存在。
 */
public interface MerchantAccountMessageConstant {
    String RESERVED = "该账号前缀由商家中心保留，请更换员工账号";
    String LOCKED = "登录失败次数过多，账号已临时锁定，请在锁定 15 分钟后重试";
    String REUSED = "新密码不能与当前密码相同";
    String CHANGED = "账号不可管理或已发生变化，请刷新后重试";
}
