package com.ease2k.life.user.utils;

import cn.hutool.crypto.SecureUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 邮箱摘要生成工具
 */
@Component
public class EmailHmacUtils {
    private final byte[] key;

    /**
     * 启动时校验独立密钥，避免使用空密钥或长度错误的配置
     * @param secret 邮箱摘要密钥配置
     */
    public EmailHmacUtils(@Value("${review.email-hmac-secret}") String secret) {
        key = Base64.getDecoder().decode(secret);
        Assert.isTrue(key.length == 32, "EMAIL_HMAC_SECRET 经 Base64 解码后必须为 32 字节");
    }

    /**
     * 使用规范化邮箱生成 Redis 键后缀，每次独立计算以避免并发共享摘要状态
     * @param normalizedEmail 规范化后的邮箱
     * @return 用于 Redis 键的邮箱摘要
     */
    public String digest(String normalizedEmail) {
        return SecureUtil.hmacSha256(key).digestHex(normalizedEmail, StandardCharsets.UTF_8);
    }
}
