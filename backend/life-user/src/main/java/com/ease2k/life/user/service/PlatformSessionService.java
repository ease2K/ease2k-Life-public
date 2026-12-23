package com.ease2k.life.user.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.user.entity.User;
import com.ease2k.life.user.utils.LoginKeys;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 管理平台登录令牌，保持 Redis 中的用户摘要与续期规则兼容。
 */
@Service
@RequiredArgsConstructor
public class PlatformSessionService {
    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 两种登录方式共用相同的令牌和用户摘要
     * @param user 已通过验证的用户
     * @return 登录令牌
     */
    public String createSession(User user) {
        UserDTO userDTO = new UserDTO();
        userDTO.setId(user.getId());
        userDTO.setNickName(user.getNickName());
        userDTO.setIcon(user.getIcon());
        String token = UUID.randomUUID().toString().replace("-", "");
        stringRedisTemplate.opsForValue().set(
                LoginKeys.LOGIN_USER_KEY + token, JSONUtil.toJsonStr(userDTO),
                LoginKeys.LOGIN_USER_TTL);
        return token;
    }

    /**
     * 仅在成功续期后恢复登录态
     * @param token 当前请求的令牌
     */
    public void restore(String token) {
        String key = LoginKeys.LOGIN_USER_KEY + token;
        String json = stringRedisTemplate.opsForValue().get(key);
        if (StrUtil.isNotBlank(json)) {
            UserDTO user = JSONUtil.toBean(json, UserDTO.class);
            // 按登录时的有效期续期，令牌已过期或注销时不恢复用户。
            if (user.getId() != null && Boolean.TRUE.equals(
                    stringRedisTemplate.expire(key, LoginKeys.LOGIN_USER_TTL))) {
                UserHolder.saveUser(user);
            }
        }
    }

    /**
     * 仅移除本次登录的令牌，保留其他设备的登录状态
     * @param token 当前登录令牌
     */
    public void logout(String token) {
        stringRedisTemplate.delete(LoginKeys.LOGIN_USER_KEY + token);
    }
}
