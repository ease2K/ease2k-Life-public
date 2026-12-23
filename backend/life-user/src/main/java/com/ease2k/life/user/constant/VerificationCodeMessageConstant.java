package com.ease2k.life.user.constant;

/**
 * 验证码异常提示
 */
public final class VerificationCodeMessageConstant {

    /**
     * 禁止实例化常量类
     */
    private VerificationCodeMessageConstant() {}

    public static final String CODE_SEND_TOO_FREQUENT = "验证码发送过于频繁，请稍后再试";
    public static final String CODE_INVALID = "验证码错误或已过期";
}
