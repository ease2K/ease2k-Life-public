package com.ease2k.life.review.utils;

import com.ease2k.life.user.utils.LoginKeys;

import java.time.Duration;

/**
 * Redis 键前缀与有效期
 */
public class RedisConstants {
    // 邮箱验证码键前缀
    public static final String EMAIL_CODE_KEY = LoginKeys.EMAIL_CODE_KEY;
    // 邮箱验证码发送间隔键前缀
    public static final String EMAIL_CODE_LIMIT_KEY = LoginKeys.EMAIL_CODE_LIMIT_KEY;
    // 邮箱验证码发送间隔时长
    public static final Duration EMAIL_CODE_LIMIT_TTL = LoginKeys.EMAIL_CODE_LIMIT_TTL;
    // 邮箱验证码有效期
    public static final Duration EMAIL_CODE_TTL = LoginKeys.EMAIL_CODE_TTL;
    // 登录用户信息键前缀
    public static final String LOGIN_USER_KEY = LoginKeys.LOGIN_USER_KEY;
    // 登录状态有效期，每次有效访问后重新计时
    public static final Duration LOGIN_USER_TTL = LoginKeys.LOGIN_USER_TTL;

    // 空值缓存有效期
    public static final Duration CACHE_NULL_TTL = Duration.ofMinutes(2);

    // 回填标识的最长保留时间，限制异常退出后的残留
    public static final Duration CACHE_PUBLISH_TTL = Duration.ofMinutes(5);

    // 秒杀库存键前缀
    public static final String SECKILL_STOCK_KEY = "seckill:stock:";
    // 笔记点赞榜键前缀，后接笔记 ID 与同步版本
    public static final String BLOG_LIKED_KEY = "blog:rank:";
    // 同一方向的关注与取关共用一把锁，后接发起人 ID 和目标 ID。
    public static final String FOLLOW_LOCK_KEY = "lock:follow:";
    // 关注动态键前缀
    public static final String FEED_KEY = "feed:";
    // 商铺地理位置键前缀
    public static final String SHOP_GEO_KEY = com.ease2k.life.merchant.service.ShopGeoService.SHOP_GEO_KEY;
    // 用户签到记录键前缀
    public static final String USER_SIGN_KEY = "sign:";
}
