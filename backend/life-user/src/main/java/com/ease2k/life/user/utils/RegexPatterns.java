package com.ease2k.life.user.utils;

/**
 * 邮箱和验证码的正则表达式
 */
public abstract class RegexPatterns {
    // 邮箱地址格式，兼容常见的点号和加号别名。
    public static final String EMAIL_REGEX = "^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$";
    // 验证码由 6 位数字组成
    public static final String VERIFY_CODE_REGEX = "^[0-9]{6}$";

}
