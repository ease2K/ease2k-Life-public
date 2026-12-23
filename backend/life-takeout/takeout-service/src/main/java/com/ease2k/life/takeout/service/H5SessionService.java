package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.entity.User;
import com.ease2k.life.takeout.exception.BaseException;
import com.ease2k.life.takeout.mapper.UserMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * 创建和恢复独立于 Life 账号的访客身份。
 */
@Service
public class H5SessionService {

    private static final SecureRandom RANDOM = new SecureRandom();

    // 首次计数设置 60 秒有效期，恢复已有访客时跳过限流。
    private static final RedisScript<Long> ATTEMPT =
            RedisScript.of(new ClassPathResource("lua/guest/limit-registration.lua"), Long.class);

    private final StringRedisTemplate redis;
    private final UserMapper userMapper;

    /**
     * 注入访客注册限流和账号存储。
     * @param redis 限流计数存储
     * @param userMapper 顾客数据访问接口
     */
    public H5SessionService(StringRedisTemplate redis, UserMapper userMapper) {
        this.redis = redis;
        this.userMapper = userMapper;
    }

    /**
     * 优先恢复已有访客，只有明确请求创建时才写入账号。
     * @param credential 浏览器访客凭据
     * @param create 是否允许创建访客
     * @param remoteAddress 注册限流使用的客户端地址
     * @return 访客会话，仅查询且未匹配时返回 null
     * @throws BaseException 注册请求触发限流
     */
    public GuestSession guest(String credential, boolean create, String remoteAddress) {
        if (isCredential(credential)) {
            User existing = userMapper.getByOpenid(guestOpenid(credential));
            if (existing != null) {
                return new GuestSession(existing.getId(), credential, false);
            }
        }
        if (!create) {
            return null;
        }
        limit("guest:" + remoteAddress, 120);
        String issued = newCredential();
        User guest = User.builder().openid(guestOpenid(issued)).createTime(LocalDateTime.now()).build();
        userMapper.insert(guest);
        return new GuestSession(guest.getId(), issued, true);
    }

    /**
     * 使用摘要定位访客，数据库不保存凭据原文。
     * @param credential 访客凭据
     * @return 带访客前缀的账号标识
     */
    private String guestOpenid(String credential) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(credential.getBytes(StandardCharsets.US_ASCII));
            // 截取摘要，带上访客前缀后不超过 31 个字符。
            return "h5:" + Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(hash, 21));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(MessageConstant.SHA_256_UNAVAILABLE, ex);
        }
    }

    /**
     * 按分钟限制访客注册次数。
     * @param key 计数维度
     * @param maximum 每分钟允许的请求数
     * @throws BaseException 计数为空或超过上限
     */
    private void limit(String key, long maximum) {
        Long count = redis.execute(ATTEMPT, List.of("user:h5:rate:" + key));
        if (count == null || count > maximum) {
            throw new BaseException(MessageConstant.H5_SESSION_RATE_LIMITED);
        }
    }

    /**
     * 校验凭据长度和字符范围。
     * @param value 待检查的凭据
     * @return 是否符合访客凭据格式
     */
    private boolean isCredential(String value) {
        return value != null && value.matches("[A-Za-z0-9_-]{43}");
    }

    /**
     * 生成随机访客凭据。
     * @return 适合写入 Cookie 的无填充编码
     */
    private String newCredential() {
        byte[] randomBytes = new byte[32];
        RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    /**
     * 访客会话仅在服务端传递，凭据由控制器写入 HttpOnly Cookie。
     * @param userId 顾客编号
     * @param credential 访客凭据
     * @param created 是否为本次新建
     */
    public record GuestSession(Long userId, String credential, boolean created) {
    }
}
