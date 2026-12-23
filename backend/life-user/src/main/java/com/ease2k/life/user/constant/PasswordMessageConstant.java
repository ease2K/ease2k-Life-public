package com.ease2k.life.user.constant;

/**
 * 密码异常提示
 */
public final class PasswordMessageConstant {

    /**
     * 禁止实例化常量类
     */
    private PasswordMessageConstant() {}

    public static final String PASSWORD_ERROR = "邮箱或密码不正确";
    public static final String PASSWORD_FORMAT_INVALID = "密码至少 8 个字符且不超过 72 字节，须包含大写字母、小写字母、数字和特殊符号";
}
