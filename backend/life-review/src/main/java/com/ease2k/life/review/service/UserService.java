package com.ease2k.life.review.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ease2k.life.user.dto.LoginFormDTO;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.entity.User;

/**
 * 用户服务接口
 */
public interface UserService extends IService<User> {

    /**
     * 发送邮箱登录验证码
     * @param email 收件邮箱
     * @return 发送结果
     */
    default Result sendCode(String email) {
        return sendCode(email, null);
    }

    /**
     * 按客户端地址限制认证请求
     * @param email 收件邮箱
     * @param remoteIp 客户端地址
     * @return 认证操作结果
     */
    Result sendCode(String email, String remoteIp);

    /**
     * 邮箱登录，仅验证码登录可自动注册
     * @param loginForm 邮箱及验证码或密码
     * @return 包含登录令牌的响应
     */
    default Result login(LoginFormDTO loginForm) {
        return login(loginForm, null);
    }

    /**
     * 按客户端地址限制认证请求
     * @param loginForm 邮箱及验证码或密码
     * @param remoteIp 客户端地址
     * @return 认证操作结果
     */
    Result login(LoginFormDTO loginForm, String remoteIp);

    /**
     * 验证邮箱后为已有账号设置或重置密码
     * @param form 邮箱、验证码和新密码
     * @return 密码设置结果
     */
    Result setPassword(LoginFormDTO form);

    /**
     * 注销当前令牌
     * @param token 当前登录令牌
     * @return 退出结果
     */
    Result logout(String token);
}
