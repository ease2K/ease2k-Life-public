package com.ease2k.life.server.analytics;

import com.ease2k.life.server.constant.AnalyticsMessageConstant;
import com.ease2k.life.server.exception.AnalyticsException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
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
                return existing.join();
            } catch (CompletionException failed) {
                throw new AnalyticsException(AnalyticsMessageConstant.UNAVAILABLE);
            }
        }
        try {
            Map<String, Object> data = read(key);
            if (data == null) {
                data = query.get();
                try {
                    int jitter = ThreadLocalRandom.current().nextInt(ttl / 10 + 1);
                    redis.opsForValue().set(key, JSON.writeValueAsString(data), Duration.ofSeconds(ttl - jitter));
                } catch (RuntimeException failure) {
                    log.warn("统计缓存写入失败：{}", failure.getClass().getSimpleName());
                }
            }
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
     * 缓存损坏或停机时回源，不缓存空白替代结果。
     * @param key 聚合缓存键
     * @return 命中值或空
     */
    private Map<String, Object> read(String key) {
        try {
            String raw = redis.opsForValue().get(key);
            return raw == null ? null : JSON.readValue(raw, TYPE);
        } catch (RuntimeException failure) {
            log.warn("统计缓存读取失败：{}", failure.getClass().getSimpleName());
            return null;
        }
    }
}
