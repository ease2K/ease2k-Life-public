package com.ease2k.life.user;

import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.utils.LoginKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.OptionalLong;
import java.util.UUID;

/**
 * 点餐会话绑定到本次平台登录，注销范围由调用入口决定。
 */
@Service
@RequiredArgsConstructor
public class CustomerSessionService {
    private static final String PREFIX = "life:customer:";
    private final StringRedisTemplate redis;
    private final PlatformSessionService platformSessions;

    /**
     * 两部分由浏览器分开保存，禁止将凭据拼入跳转地址。
     * @param selector 标签页标识
     * @param proof 仅通过 HttpOnly Cookie 传递的凭据
     */
    public record Session(String selector, String proof) {
        /**
         * 避免日志输出会话凭据。
         * @return 隐去凭据的描述
         */
        @Override
        public String toString() {
            return "CustomerSession[redacted]";
        }
    }

    /**
     * 创建独立点餐会话，不延长原登录的有效期。
     * @param customerId 外卖顾客编号
     * @param token 已认证的平台令牌
     * @return 本次进入的标识与凭据
     */
    public Session issue(long customerId, String token) {
        String selector = customerId + "." + UUID.randomUUID();
        String proof = UUID.randomUUID().toString();
        redis.opsForValue().set(PREFIX + selector + ":" + proof, LoginKeys.LOGIN_USER_KEY + token,
                LoginKeys.LOGIN_USER_TTL);
        return new Session(selector, proof);
    }

    /**
     * 标签页、浏览器凭据和父登录必须同时有效，退出点餐只删除当前会话。
     * @param selector 标签页标识
     * @param proof 浏览器凭据
     * @param logout 是否退出当前点餐会话
     * @return 已验证的外卖顾客编号，凭据失效时为空
     */
    public OptionalLong authenticate(String selector, String proof, boolean logout) {
        if (selector == null || !selector.matches("[1-9][0-9]{0,17}[.][a-f0-9-]{36}")
                || proof == null || !proof.matches("[a-f0-9-]{36}")) {
            return OptionalLong.empty();
        }
        String key = PREFIX + selector + ":" + proof;
        String parent = redis.opsForValue().get(key);
        // 封禁或改密后父键仍可能存在，退出时也须先核对账号版本。
        if (!platformSessions.isParentActive(parent)) {
            return OptionalLong.empty();
        }
        if (logout) redis.delete(key);
        return OptionalLong.of(Long.parseLong(selector.substring(0, selector.indexOf('.'))));
    }
}
