package com.ease2k.life.server.analytics;

import com.ease2k.life.server.constant.AnalyticsMessageConstant;
import com.ease2k.life.server.exception.AnalyticsException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

/**
 * 仅在平台鉴权后共享聚合结果。同一实例并发未命中只执行一次查询。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AnalyticsCacheService {
    private static final String PREFIX = "life:analytics:v1:";
    private static final JsonMapper JSON = new JsonMapper();
    private static final TypeReference<Map<String, Object>> TYPE = new TypeReference<>() {};
    // 单键租约与缓存值互斥。租约到期后旧持有者不能覆盖后来者的结果。
    // 覆盖慢查询，等待预算额外留两秒供接管。
    private static final int LEASE_SECONDS = 6;
    @Value("${life.analytics.block-ms:200}")
    private long blockMs = 200;
    private static final String LEASE = "loading:";
    private static final DefaultRedisScript<Long> FINISH = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            if ARGV[2] == '' then return redis.call('DEL', KEYS[1]) end
            redis.call('SET', KEYS[1], ARGV[2], 'EX', ARGV[3])
            return 1
            """, Long.class);
    // 每次租约只发送一个短期完成标记，不复制聚合数据，多个等待者可独立读取。
    private static final DefaultRedisScript<Long> SIGNAL = new DefaultRedisScript<>("""
            redis.call('XADD', KEYS[1], '*', 'done', '1')
            return redis.call('EXPIRE', KEYS[1], 8)
            """, Long.class);
    // 交易用户去重持有买家集合，单独限流，给概览等请求保留回源机会。
    private final Semaphore buyers = new Semaphore(2);
    private final Semaphore reports = new Semaphore(4);
    private final StringRedisTemplate redis;
    private final ConcurrentMap<String, CompletableFuture<Map<String, Object>>> loading = new ConcurrentHashMap<>();

    /**
     * 历史周期仍可能发生退款回扣，最多保留五分钟。
     * @param name 已校验的主题及筛选项
     * @param range 日期范围，待办为无日期的当前快照
     * @param query 只读查询
     * @return 聚合值
     * @throws AnalyticsException 数据源查询失败
     */
    public Map<String, Object> get(String name, AnalyticsRange range, Supplier<Map<String, Object>> query) {
        String key = PREFIX + name;
        int ttl = 15;
        if (range != null) {
            key += ":" + range.start() + ":" + range.end();
            ttl = range.end().isBefore(LocalDate.now(AnalyticsRange.ZONE)) ? 300 : range.days() == 1 ? 30 : 60;
        }
        var pending = new CompletableFuture<Map<String, Object>>();
        var existing = loading.putIfAbsent(key, pending);
        if (existing != null) {
            try {
                // 等待者退出不能取消持有者，也不能移除其正在使用的合并记录。
                return existing.get(8, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AnalyticsException(AnalyticsMessageConstant.UNAVAILABLE);
            } catch (ExecutionException | TimeoutException failed) {
                throw new AnalyticsException(AnalyticsMessageConstant.UNAVAILABLE);
            }
        }
        try {
            var data = load(key, ttl, "users".equals(name) ? buyers : reports, query);
            pending.complete(data);
            return data;
        } catch (DataAccessException failure) {
            pending.completeExceptionally(failure);
            log.error("统计查询失败：{}", failure.getClass().getSimpleName());
            throw new AnalyticsException(AnalyticsMessageConstant.UNAVAILABLE);
        } catch (RuntimeException | Error failure) {
            pending.completeExceptionally(failure);
            throw failure;
        } finally {
            loading.remove(key, pending);
        }
    }

    /**
     * 热读只发一次 GET。冷读竞争短租约，持有者异常退出后其他实例可以接管。
     * @param key 聚合键
     * @param ttl 最大缓存秒数
     * @param permits 当前报表的实例级回源限额
     * @param query 双库查询
     * @return 缓存或本次回源结果
     * @throws AnalyticsException 限流、等待超时或线程中断
     */
    private Map<String, Object> load(String key, int ttl, Semaphore permits, Supplier<Map<String, Object>> query) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        String token = null;
        while (true) {
            try {
                String raw = redis.opsForValue().get(key);
                if (raw == null) {
                    String candidate = LEASE + UUID.randomUUID();
                    if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, candidate, Duration.ofSeconds(LEASE_SECONDS)))) {
                        token = candidate;
                        break;
                    }
                } else if (raw.startsWith(LEASE)) {
                    // 从流起点读，避免首次 GET 与阻塞读之间错过通知。超时再检查租约是否过期。
                    redis.opsForStream().read(StreamReadOptions.empty().count(1).block(Duration.ofMillis(Math.clamp(blockMs, 1, 200))),
                            StreamOffset.fromStart(PREFIX + raw));
                } else {
                    var value = decode(raw);
                    if (value != null) return value;
                    // 比较原字节串后才替换损坏内容，不能误删并发请求刚写入的新值。
                    String candidate = LEASE + UUID.randomUUID();
                    if (Long.valueOf(1).equals(redis.execute(FINISH, List.of(key), raw, candidate, Integer.toString(LEASE_SECONDS)))) {
                        token = candidate;
                        break;
                    }
                }
            } catch (RuntimeException failure) {
                // Redis 不可用或键类型错误时仅做本地回源，不覆盖未知所有者的数据。
                log.warn("统计缓存读取失败：{}", failure.getClass().getSimpleName());
                break;
            }
            if (System.nanoTime() >= deadline) throw new AnalyticsException(AnalyticsMessageConstant.UNAVAILABLE);
        }
        Map<String, Object> result = null;
        try {
            if (!permits.tryAcquire()) throw new AnalyticsException(AnalyticsMessageConstant.UNAVAILABLE);
            try {
                result = query.get();
                return result;
            } finally {
                permits.release();
            }
        } finally {
            if (token != null) finish(key, token, result, ttl);
        }
    }

    /**
     * 无法解析的聚合对象需要重新构建，避免损坏值持续穿透到数据库。
     * @param raw 缓存原文
     * @return 聚合结果，损坏或空对象返回空
     */
    private Map<String, Object> decode(String raw) {
        try {
            Map<String, Object> value = JSON.readValue(raw, TYPE);
            return value == null || value.isEmpty() ? null : value;
        } catch (tools.jackson.core.JacksonException invalid) {
            return null;
        }
    }

    /**
     * 成功才写入缓存，失败只释放自己的租约。写入故障不改变真实查询结果。
     * @param key 聚合键
     * @param token 本次租约
     * @param result 查询结果，空表示失败
     * @param ttl 最大缓存秒数
     */
    private void finish(String key, String token, Map<String, Object> result, int ttl) {
        try {
            int seconds = ttl - ThreadLocalRandom.current().nextInt(ttl / 10 + 1);
            Long updated = redis.execute(FINISH, List.of(key), token,
                    result == null ? "" : JSON.writeValueAsString(result), Integer.toString(seconds));
            if (Long.valueOf(1).equals(updated)) redis.execute(SIGNAL, List.of(PREFIX + token));
        } catch (RuntimeException failure) {
            log.warn("统计缓存写入失败：{}", failure.getClass().getSimpleName());
        }
    }
}
