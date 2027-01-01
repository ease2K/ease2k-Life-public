package com.ease2k.life.review.service.impl;

import com.ease2k.life.user.service.impl.AuthService;
import com.ease2k.life.user.service.impl.UserRecords;

import com.ease2k.life.user.dto.LoginFormDTO;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 保留点评的用户服务接口和响应格式，认证交给用户中心。
 */
@Service
@RequiredArgsConstructor
@Qualifier("reviewTransactionManager")
public class UserServiceImpl extends UserRecords implements UserService {
    private final AuthService auth;

    /**
     * 发送邮箱验证码，同一邮箱每分钟最多发送一次
     * @param email 收件邮箱
     * @param remoteIp 客户端地址
     * @return 发送结果
     */
    @Override
    public Result sendCode(String email, String remoteIp) {
        auth.sendCode(email, remoteIp);
        return Result.ok();
    }

    /**
     * 验证码和密码二选一，仅验证码登录允许注册
     * @param form 邮箱及验证码或密码
     * @param remoteIp 客户端地址
     * @return 包含登录令牌的响应
     */
    @Override
    public Result login(LoginFormDTO form, String remoteIp) {
        return Result.ok(auth.login(form, remoteIp));
    }

    /**
     * 设置和重置都必须验证邮箱，未注册的邮箱不会创建账号
     * @param form 邮箱、验证码和新密码
     * @return 密码设置结果
     */
    @Override
    public Result setPassword(LoginFormDTO form) {
        auth.setPassword(form);
        return Result.ok();
    }

    /**
     * 仅移除本次登录的令牌，保留其他设备的登录状态
     * @param token 当前登录令牌
     * @return 退出结果
     */
    @Override
    public Result logout(String token) {
        auth.logout(token);
        return Result.ok();
    }
}
