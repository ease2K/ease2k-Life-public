package com.ease2k.life.user.constant;

/**
 * 邮箱异常提示
 */
public final class EmailMessageConstant {

    /**
     * 禁止实例化常量类
     */
    private EmailMessageConstant() {}

    public static final String EMAIL_INVALID = "邮箱格式不正确";
    public static final String MAIL_NOT_CONFIGURED = "邮件服务尚未配置";
    public static final String MAIL_SEND_FAILED = "验证码邮件发送失败，请稍后重试";
}
