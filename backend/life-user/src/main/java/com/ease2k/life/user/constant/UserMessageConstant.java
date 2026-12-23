package com.ease2k.life.user.constant;

/**
 * 用户异常提示
 */
public final class UserMessageConstant {

    /**
     * 禁止实例化常量类
     */
    private UserMessageConstant() {}

    public static final String USER_CREATE_FAILED = "创建用户失败，请重新获取验证码";
    public static final String USER_NOT_REGISTERED = "请先使用邮箱验证码登录注册";
}
