package com.ease2k.life.review.cache;

import com.ease2k.life.common.cache.CacheTtl;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

/**
 * 按业务配置重建策略、新鲜期、随机延长时间和过期宽限期
 */
@Getter
@RequiredArgsConstructor
public enum CachePolicy {

    // 所有城市共用分类，修改时事务提交后主动失效。
    TYPES("shop-types", CacheStrategy.MUTEX, Duration.ofMinutes(5), Duration.ofSeconds(30), Duration.ZERO),
    SHOP("shop", CacheStrategy.MUTEX, Duration.ofMinutes(30), Duration.ofMinutes(3), Duration.ZERO),
    // 仅供公开笔记内容使用，用户点赞状态等个性化字段应在读取后单独填充。
    BLOG("blog", CacheStrategy.LOGICAL_EXPIRE, Duration.ofMinutes(15), Duration.ofMinutes(1), Duration.ofMinutes(5));

    // 区分不同业务的缓存键前缀。
    private final String namespace;
    // 缓存过期后的重建方式。
    private final CacheStrategy strategy;
    // 基础有效期。
    private final Duration ttl;
    // 随机延长时间的上限。
    private final Duration jitter;
    // 逻辑过期后允许读取旧值的时长。
    private final Duration grace;

    /**
     * 保留已有缓存键格式
     * @param id 业务记录 ID
     * @return 缓存键
     */
    String key(Object id) {
        return "cache:" + namespace + ":" + id;
    }

    /**
     * 每个业务的每条记录独立竞争重建锁
     * @param id 业务记录 ID
     * @return 缓存重建锁键
     */
    String lockKey(Object id) {
        return "review:lock:" + key(id);
    }

    /**
     * 数据更新只撤销回填资格，锁由持有线程释放
     * @param id 业务记录 ID
     * @return 回填资格键
     */
    String publishKey(Object id) {
        return "review:publish:" + key(id);
    }

    /**
     * 逻辑过期额外保留一段宽限期，Redis 到期后彻底淘汰旧数据
     * @return 包含随机延长时间及适用宽限期的缓存有效期
     */
    Duration nextTtl() {
        Duration fresh = ttl.plus(CacheTtl.between(0, Math.toIntExact(jitter.toMillis()), ChronoUnit.MILLIS));
        return strategy == CacheStrategy.LOGICAL_EXPIRE ? fresh.plus(grace) : fresh;
    }
}
