package com.ease2k.life.marketing.utils;

import com.ease2k.life.marketing.constant.IdGenerationMessageConstant;
import com.ease2k.life.marketing.exception.IdGenerationException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 使用 UTC 秒数和 Redis 日序列为各业务生成全局唯一 ID
 */
@Component
@RequiredArgsConstructor
public class RedisIdWorker {
    // 从 2022 年元旦 UTC 零时起算，时间差占正 long 的高 31 位。
    private static final long BEGIN_SECONDS = Instant.parse("2022-01-01T00:00:00Z").getEpochSecond();
    // 按 UTC 自然日划分计数器，首次发号后保留两天。
    private static final long SECONDS_PER_DAY = Duration.ofDays(1).toSeconds();
    private static final long SEQUENCE_TTL_SECONDS = Duration.ofDays(2).toSeconds();
    // 低 32 位保存当日序列，超过上限会占用时间位。
    private static final int SEQUENCE_BITS = 32;
    private static final long MAX_SEQUENCE = (1L << SEQUENCE_BITS) - 1;
    // 沿用秒杀的历史键，保证新旧实例和所有业务共享同一计数器。
    private static final String SEQUENCE_PREFIX = "review:{seckill}:seq:";
    // 每日序列首次递增时设置两天有效期，避免当天计数提前归零。
    private static final RedisScript<Long> SEQUENCE =
            RedisScript.of(new ClassPathResource("lua/id/sequence.lua"), Long.class);

    private final StringRedisTemplate redis;

    /**
     * 在共享 Redis 计数器上分配一个 ID
     * @return 高位为相对秒数、低位为当日序列的正整数
     * @throws IdGenerationException 时间超出可表示范围或未取得有效的当日序列时抛出
     */
    public long nextId() {
        long now = Instant.now().getEpochSecond();
        long elapsed = now - BEGIN_SECONDS;
        // 时间差越界时拒绝发号，避免符号位被占用。
        if (elapsed < 0 || elapsed > Integer.MAX_VALUE) {
            throw new IdGenerationException(IdGenerationMessageConstant.UNAVAILABLE);
        }
        // 同一次取时决定 UTC 日期和时间位，避免跨午夜时两者不一致。
        String key = SEQUENCE_PREFIX + now / SECONDS_PER_DAY;
        Long sequence = redis.execute(SEQUENCE, List.of(key), Long.toString(SEQUENCE_TTL_SECONDS));
        if (sequence == null || sequence <= 0 || sequence > MAX_SEQUENCE) {
            throw new IdGenerationException(IdGenerationMessageConstant.UNAVAILABLE);
        }
        return (elapsed << SEQUENCE_BITS) | sequence;
    }
}
