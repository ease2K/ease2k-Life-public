package com.ease2k.life.marketing.utils;

import com.ease2k.life.marketing.constant.VoucherMessageConstant;
import com.ease2k.life.marketing.exception.IdGenerationException;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.service.impl.SeckillQueue;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证全局 ID 的序列边界、秒杀错误提示和跨实例唯一性
 */
class RedisIdWorkerTest {
    // 独立声明历史 ID 格式，确保生产代码改动后仍能解码已有订单号。
    private static final Instant ID_EPOCH = Instant.parse("2022-01-01T00:00:00Z");
    private static final int SEQUENCE_BITS = Integer.SIZE;
    private static final long MAX_SEQUENCE = Integer.toUnsignedLong(-1);
    private static final long SEQUENCE_TTL_SECONDS = Duration.ofDays(2).toSeconds();
    // 两个实例共享线程池并发发号。
    private static final int THREAD_COUNT = 8;
    private static final int ID_COUNT = 500;

    /**
     * 模拟 Redis 返回最大合法序列、溢出值和空值，验证低位与秒杀异常转换
     */
    @Test
    void sequenceBounds() {
        var redis = mock(StringRedisTemplate.class);
        var worker = new RedisIdWorker(redis);
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), anyList(),
                eq(Long.toString(SEQUENCE_TTL_SECONDS))))
                .thenReturn(MAX_SEQUENCE, MAX_SEQUENCE + 1, 0L, null);
        assertThat(worker.nextId() & MAX_SEQUENCE).isEqualTo(MAX_SEQUENCE);
        assertThatThrownBy(worker::nextId).isInstanceOf(IdGenerationException.class);
        assertThatThrownBy(worker::nextId).isInstanceOf(IdGenerationException.class);
        // 空序列应在访问库存和数据库之前转换为原有的秒杀繁忙提示。
        var queue = new SeckillQueue(redis, worker, null, null);
        assertThatThrownBy(() -> queue.reserve(1L, 1L))
                .isInstanceOf(VoucherException.class).hasMessage(VoucherMessageConstant.BUSY);
    }

    /**
     * 在指定的独立 Redis 上交替调用两个组件实例，核对并发生成的 ID 和历史键有效期
     * @throws Exception 并发任务执行或等待失败时抛出
     */
    @Test
    @Tag("redis")
    @EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
    void sharedSequence() throws Exception {
        var factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("cache.test.port"));
        factory.afterPropertiesSet();
        try (var pool = Executors.newFixedThreadPool(THREAD_COUNT)) {
            var redis = new StringRedisTemplate(factory);
            var workers = new RedisIdWorker[]{new RedisIdWorker(redis), new RedisIdWorker(redis)};
            var results = new ArrayList<Future<Long>>();
            for (int i = 0; i < ID_COUNT; i++) {
                results.add(pool.submit(workers[i % workers.length]::nextId));
            }
            var ids = new HashSet<Long>();
            for (var result : results) {
                assertThat(ids.add(result.get())).isTrue();
            }
            // 从 ID 反推 UTC 日期，避免测试跨午夜时检查错误的计数器。
            long elapsed = results.getFirst().get() >>> SEQUENCE_BITS;
            long day = ID_EPOCH.plusSeconds(elapsed).atOffset(ZoneOffset.UTC).toLocalDate().toEpochDay();
            assertThat(redis.getExpire("review:{seckill}:seq:" + day)).isBetween(1L, SEQUENCE_TTL_SECONDS);
        } finally {
            factory.destroy();
        }
    }
}
