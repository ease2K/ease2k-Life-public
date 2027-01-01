package com.ease2k.life.takeout.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;

/**
 * 使用 HS256 签发和验证外卖身份令牌。
 */
public class JwtUtil {
    /**
     * 复制业务声明，统一设置签发时间和过期时间。
     * @param secretKey UTF-8 编码至少 32 字节的密钥
     * @param ttlMillis 有效期（毫秒）
     * @param claims 业务声明，可传入不可变集合
     * @return 已签名的令牌
     * @throws JwtException 密钥强度不足或签名失败
     */
    public static String createJWT(String secretKey, long ttlMillis, Map<String, Object> claims) {
        var key = Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8));
        long now = System.currentTimeMillis();
        return Jwts.builder().claims(claims)
                .issuedAt(new Date(now))
                .expiration(new Date(now + ttlMillis))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * 验证签名和有效期，兼容未携带签发时间的旧令牌。
     * @param secretKey 与签发端一致的密钥
     * @param token 已签名的令牌
     * @return 验证通过的声明
     * @throws JwtException 密钥强度不足、签名无效或令牌过期
     * @throws IllegalArgumentException 令牌为空
     */
    public static Claims parseJWT(String secretKey, String token) {
        var key = Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8));
        return Jwts.parser().verifyWith(key)
                .sig().clear().add(Jwts.SIG.HS256).and()
                .build().parseSignedClaims(token).getPayload();
    }
}
