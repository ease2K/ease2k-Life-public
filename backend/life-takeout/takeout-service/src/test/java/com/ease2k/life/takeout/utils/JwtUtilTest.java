package com.ease2k.life.takeout.utils;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.security.SignatureException;
import io.jsonwebtoken.security.WeakKeyException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证令牌时间、身份声明与密钥长度边界。
 */
class JwtUtilTest {
    private static final String KEY = "测试".repeat(5) + "ab";

    /**
     * 恰好 32 字节的密钥应能签发并验证不可变声明。
     */
    @Test
    void preservesClaimsAndLifetime() {
        var token = JwtUtil.createJWT(KEY, 60_000, Map.of("empId", 7, "credentialVersion", 3));
        var claims = JwtUtil.parseJWT(KEY, token);
        assertThat(claims).containsEntry("empId", 7).containsEntry("credentialVersion", 3);
        assertThat(claims.getExpiration().getTime() - claims.getIssuedAt().getTime()).isEqualTo(60_000L);
    }

    /**
     * 验证过期令牌和签名首字符被修改的令牌都会被拒绝。
     */
    @Test
    void rejectsExpiredAndModifiedTokens() {
        var expired = JwtUtil.createJWT(KEY, -60_000, Map.of());
        assertThatThrownBy(() -> JwtUtil.parseJWT(KEY, expired)).isInstanceOf(ExpiredJwtException.class);
        var token = JwtUtil.createJWT(KEY, 60_000, Map.of("userId", 9));
        int index = token.lastIndexOf('.') + 1;
        var modified = token.substring(0, index) + (token.charAt(index) == 'A' ? 'B' : 'A') + token.substring(index + 1);
        assertThatThrownBy(() -> JwtUtil.parseJWT(KEY, modified)).isInstanceOf(SignatureException.class);
    }

    /**
     * 签发和验签均拒绝 31 字节的密钥。
     */
    @Test
    void rejectsShortKeys() {
        var weak = KEY.substring(1) + "ab";
        var token = JwtUtil.createJWT(KEY, 60_000, Map.of());
        assertThatThrownBy(() -> JwtUtil.createJWT(weak, 60_000, Map.of())).isInstanceOf(WeakKeyException.class);
        assertThatThrownBy(() -> JwtUtil.parseJWT(weak, token)).isInstanceOf(WeakKeyException.class);
    }
}
