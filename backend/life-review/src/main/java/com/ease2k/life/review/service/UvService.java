package com.ease2k.life.review.service;

import com.ease2k.life.merchant.service.ShopService;

import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * 全站及单店每日独立访客估算
 */
@Service
@RequiredArgsConstructor
public class UvService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final RedisScript<Long> VISIT = RedisScript.of(new ClassPathResource("lua/uv.lua"), Long.class);
    private final StringRedisTemplate redis;
    private final ShopService shops;

    /**
     * 按服务端北京时间统计，复用商铺详情缓存，避免给不存在的店创建统计键
     * @param shopId 商铺 ID，空表示全站
     * @param visitor 浏览器标识，空表示只查询
     * @return 当日访客估算值
     * @throws com.ease2k.life.merchant.exception.ShopException 商铺不存在
     */
    public long today(Long shopId, UUID visitor) {
        if (shopId != null) shops.queryShopById(shopId);
        return count(shopId, visitor, LocalDate.now(ZONE));
    }

    /**
     * 每个统计范围每天独立去重，查询空键时返回零
     * @param shopId 商铺 ID，空表示全站
     * @param visitor 浏览器标识，空表示只查询
     * @param date 统计日期
     * @return 独立访客估算值
     */
    long count(Long shopId, UUID visitor, LocalDate date) {
        String scope = shopId == null ? "site" : "shop:" + shopId;
        String key = "review:uv:" + scope + ":" + date;
        if (visitor == null) return redis.opsForHyperLogLog().size(key);
        return redis.execute(VISIT, List.of(key), visitor.toString());
    }
}
