package com.ease2k.life.user.utils;

import java.time.Duration;

/**
 * 平台登录与点餐会话共用的存储契约。
 */
public final class LoginKeys {
    /**
     * 禁止实例化常量类。
     */
    private LoginKeys() {}

    // 首次注册的默认昵称前缀。
    public static final String USER_NICK_NAME_PREFIX = "user_";
    // 邮箱验证码键前缀
    public static final String EMAIL_CODE_KEY = "login:email:code:";
    // 邮箱验证码发送间隔键前缀
    public static final String EMAIL_CODE_LIMIT_KEY = "login:email:limit:";
    // 邮箱验证码发送间隔时长
    public static final Duration EMAIL_CODE_LIMIT_TTL = Duration.ofSeconds(60);
    // 邮箱验证码有效期
    public static final Duration EMAIL_CODE_TTL = Duration.ofMinutes(5);
    // 登录用户信息键前缀
    public static final String LOGIN_USER_KEY = "login:token:";
    // 登录状态有效期，每次有效访问后重新计时
    public static final Duration LOGIN_USER_TTL = Duration.ofHours(24);
}
