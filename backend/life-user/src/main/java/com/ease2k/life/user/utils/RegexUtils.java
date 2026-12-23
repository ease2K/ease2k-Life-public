package com.ease2k.life.user.utils;

import cn.hutool.core.util.StrUtil;

/**
 * 邮箱和验证码格式校验工具
 */
public class RegexUtils {
    /**
     * 判断邮箱格式是否无效
     * @param email 邮箱地址
     * @return 为空或格式不符时返回 true
     */
    public static boolean isEmailInvalid(String email){
        // 邮箱长度与用户表字段上限保持一致。
        return email == null || email.length() > 255 || mismatch(email, RegexPatterns.EMAIL_REGEX);
    }

    /**
     * 判断验证码格式是否无效
     * @param code 验证码
     * @return 为空或格式不符时返回 true
     */
    public static boolean isCodeInvalid(String code){
        return mismatch(code, RegexPatterns.VERIFY_CODE_REGEX);
    }

    /**
     * 判断输入是否为空或不匹配指定规则
     * @param str 待校验内容
     * @param regex 正则表达式
     * @return 为空或不匹配时返回 true
     */
    private static boolean mismatch(String str, String regex){
        if (StrUtil.isBlank(str)) {
            return true;
        }
        return !str.matches(regex);
    }
}
