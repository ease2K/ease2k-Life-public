package com.ease2k.life.user.dto;

import lombok.Data;

/**
 * 邮箱登录与密码设置表单
 */
@Data
@lombok.ToString(onlyExplicitlyIncluded = true)
public class LoginFormDTO {
    // 登录邮箱
    private String email;
    // 验证码
    private String code;
    // 密码登录时为当前密码，设置或重置时为新密码
    private String password;
}
