package com.ease2k.life.review.cache;

import cn.hutool.json.JSONUtil;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.entity.ShopType;
import com.ease2k.life.merchant.service.ShopCache;
import com.ease2k.life.review.constant.SystemMessageConstant;
import com.ease2k.life.review.mapper.CacheInvalidationMapper;
import com.ease2k.life.review.utils.RedisConstants;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Redis 缓存查询、互斥重建与失效处理
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CacheClient implements ShopCache {

    private final StringRedisTemplate redis;
    private final RedissonClient locks;
    private final CacheInvalidationMapper tasks;
    // 等待其他请求完成重建时的最大重试次数。
    private static final int MAX_RETRIES = 20;

    // 同一实例、同一缓存键只允许一个请求竞争分布式锁，等待者不共享业务对象。
    private final ConcurrentHashMap<String, CountDownLatch> rebuilding = new ConcurrentHashMap<>();

    // 更新操作会撤销回填资格，校验和写入必须原子执行。
    private static final RedisScript<Long> FINISH =
            RedisScript.of(new ClassPathResource("lua/cache/finish-rebuild.lua"), Long.class);

    // 线程池饱和时放弃刷新，避免请求线程执行慢查询。
    private final ThreadPoolExecutor refreshPool = new ThreadPoolExecutor(
            0, 4, 60, TimeUnit.SECONDS, new SynchronousQueue<>(),
            Thread.ofPlatform().name("cache-refresh-", 1).factory());

    // 同时读取内容和剩余时间，避免两次读取之间发生更新。首字符表示是否进入刷新窗口。
    private static final RedisScript<String> READ_LOGICAL =
            RedisScript.of(new ClassPathResource("lua/cache/read-logical.lua"), String.class);

    /**
     * 冷启动统一互斥加载，逻辑过期的加载函数也会在后台执行，不能依赖请求线程上下文
     * @param <ID> 业务主键类型
     * @param <T> 业务数据类型
     * @param policy 缓存策略
     * @param id 业务记录 ID
     * @param type 反序列化目标类型
     * @param loader 数据加载函数
     * @return 业务数据，记录不存在时返回 null
     */
    public <ID, T> T query(CachePolicy policy, ID id, Class<T> type, Function<ID, T> loader) {
        String key = policy.key(id);
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            if (policy.getStrategy() == CacheStrategy.LOGICAL_EXPIRE) {
                String result = readLogical(policy, key);
                if (result != null) {
                    if (result.startsWith("1")) {
                        refresh(policy, id, loader);
                    }
                    return decode(result.substring(1), type);
                }
            } else {
                String json = redis.opsForValue().get(key);
                if (json != null) {
                    return decode(json, type);
                }
            }

            CountDownLatch signal = new CountDownLatch(1);
            CountDownLatch owner = rebuilding.putIfAbsent(key, signal);
            if (owner != null) {
                // 回填可能被并发更新撤销，收到通知后仍须重新读取 Redis。
                if (attempt < MAX_RETRIES) {
                    waitForCache(owner);
                }
                continue;
            }
            try {
                var lock = locks.getLock(policy.lockKey(id));
                if (lock.tryLock()) {
                    try {
                        // 等待期间可能已有其他请求回填，包括短期空值。
                        String json = redis.opsForValue().get(key);
                        return json == null ? loadAndPublish(policy, id, loader, lock) : decode(json, type);
                    } finally {
                        release(lock);
                    }
                }
                // 其他实例持锁时保留本地占位，避免同一批请求轮流竞争远端锁。
                if (attempt < MAX_RETRIES) {
                    waitForCache(signal);
                }
            } finally {
                rebuilding.remove(key, signal);
                signal.countDown();
            }
        }
        throw new QueryTimeoutException(SystemMessageConstant.CACHE_WAIT_TIMEOUT);
    }

    /**
     * 同时读取缓存内容和刷新标记
     * @param policy 缓存策略
     * @param key 缓存键
     * @return 带刷新标记的内容，未命中时返回 null
     */
    private String readLogical(CachePolicy policy, String key) {
        return redis.execute(READ_LOGICAL, List.of(key), Long.toString(policy.getGrace().toMillis()));
    }

    /**
     * 后台线程独立获得和释放锁，竞争失败时继续使用旧值
     * @param <ID> 业务主键类型
     * @param <T> 业务数据类型
     * @param policy 缓存策略
     * @param id 业务记录 ID
     * @param loader 数据加载函数
     */
    private <ID, T> void refresh(CachePolicy policy, ID id, Function<ID, T> loader) {
        try {
            refreshPool.execute(() -> {
                try {
                    var lock = locks.getLock(policy.lockKey(id));
                    if (!lock.tryLock()) return;
                    try {
                        // 任务启动前可能已经刷新或失效，只重建仍在宽限期内的记录。
                        String result = readLogical(policy, policy.key(id));
                        if (result != null && result.startsWith("1")) {
                            loadAndPublish(policy, id, loader, lock);
                        }
                    } finally {
                        release(lock);
                    }
                } catch (RuntimeException e) {
                    log.warn("缓存异步重建失败，业务类型 {}", policy, e);
                }
            });
        } catch (RejectedExecutionException e) {
            log.debug("缓存重建线程池繁忙，跳过本次刷新，业务类型 {}", policy);
        }
    }

    /**
     * 持锁回源，事务提交后被撤销的查询只能返回给当前调用方
     * @param <ID> 业务主键类型
     * @param <T> 业务数据类型
     * @param policy 缓存策略
     * @param id 业务记录 ID
     * @param loader 数据加载函数
     * @param lock 当前回源线程获得的重建锁
     * @return 加载结果，记录不存在时返回 null
     */
    private <ID, T> T loadAndPublish(CachePolicy policy, ID id, Function<ID, T> loader, RLock lock) {
        String token = UUID.randomUUID().toString();
        String tokenKey = policy.publishKey(id);
        // 标识只用于校验回填资格，加载失败后自动过期，下一次回源可直接覆盖。
        redis.opsForValue().set(tokenKey, token, RedisConstants.CACHE_PUBLISH_TTL);
        T value = loader.apply(id);
        // 续期中断时放弃回填，后续更新或新回源仍由脚本原子校验标识。
        if (!lock.isHeldByCurrentThread()) {
            return value;
        }
        Duration ttl = value == null ? RedisConstants.CACHE_NULL_TTL : policy.nextTtl();
        redis.execute(FINISH, List.of(tokenKey, policy.key(id)), token,
                value == null ? "" : JSONUtil.toJsonStr(value), Long.toString(ttl.toMillis()));
        return value;
    }

    /**
     * 看门狗续期失败时跳过释放，检查与解锁之间也可能丢失所有权。
     * @param lock 本次重建使用的锁
     */
    private void release(RLock lock) {
        try {
            if (lock.isHeldByCurrentThread()) lock.unlock();
        } catch (IllegalMonitorStateException lost) {
            log.warn("缓存重建锁已失效");
        }
    }

    /**
     * 应用停止时回收独立的缓存线程池
     */
    @PreDestroy
    void shutdown() {
        refreshPool.shutdownNow();
    }

    /**
     * 空字符串表示数据库已确认记录不存在
     * @param <T> 业务数据类型
     * @param json 缓存内容
     * @param type 反序列化目标类型
     * @return 解析后的业务数据，空值缓存返回 null
     */
    private <T> T decode(String json, Class<T> type) {
        if (json.isEmpty()) return null;
        // 分类列表的根节点为数组，不能按单个 JSON 对象解析。
        return type.isArray() ? JSONUtil.parseArray(json).toBean(type) : JSONUtil.toBean(json, type);
    }

    /**
     * 限时等待本地回填或远端重试，线程被取消时保留中断标记并立即退出
     * @param signal 本轮重建结束信号
     */
    private void waitForCache(CountDownLatch signal) {
        try {
            // 跨实例重建没有本地通知，短暂超时后由外层重读缓存。
            if (!signal.await(ThreadLocalRandom.current().nextInt(20, 41), TimeUnit.MILLISECONDS)) {
                log.trace("等待缓存回填超时，重新检查缓存");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(SystemMessageConstant.CACHE_WAIT_INTERRUPTED, e);
        }
    }

    /**
     * 提交后同时清除缓存和重建资格，避免较早的查询回填旧值
     * @param policy 缓存策略
     * @param id 业务记录 ID
     */
    public void delete(CachePolicy policy, Object id) {
        List<String> keys = List.of(policy.key(id), policy.publishKey(id));
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            redis.delete(keys);
            return;
        }
        tasks.enqueue(keys.getFirst(), keys.getLast());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 仅在数据库提交成功后撤销回填资格
             */
            @Override
            public void afterCommit() {
                try {
                    redis.delete(keys);
                } catch (RuntimeException failure) {
                    log.warn("点评数据已提交，等待缓存失效补偿", failure);
                }
            }
        });
    }

    /**
     * 批量重放已提交任务。正常提交也再删一次，避免在提交回调里占用第二条数据库连接。
     */
    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public void retryInvalidations() {
        var batch = tasks.pending();
        if (batch.isEmpty()) return;
        var keys = batch.stream().flatMap(task -> Stream.of(task.cacheKey(), task.tokenKey()))
                .distinct().toList();
        if (redis.delete(keys) != null) {
            tasks.acknowledge(batch.stream().map(CacheInvalidationMapper.Task::id).toList());
        }
    }

    /**
     * 缓存全量分类。Redis 连接异常时保持原有数据库查询能力。
     * @param loader 按展示顺序查询分类
     * @return 有序分类列表
     */
    public List<ShopType> types(Supplier<List<ShopType>> loader) {
        try {
            ShopType[] types = query(CachePolicy.TYPES, "all", ShopType[].class,
                    ignored -> loader.get().toArray(ShopType[]::new));
            return List.of(types);
        } catch (RedisConnectionFailureException | RedisException failure) {
            return loader.get();
        }
    }

    /**
     * 分类写入复用持久化补偿和回填资格保护。
     */
    @Override
    public void evictTypes() {
        delete(CachePolicy.TYPES, "all");
    }

    /**
     * 详情继续复用原互斥重建和空值缓存策略。
     * @param id 商铺编号
     * @param loader 商铺中心提供的回源查询
     * @return 商铺详情或空
     */
    @Override
    public Shop loadShop(Long id, Function<Long, Shop> loader) {
        return query(CachePolicy.SHOP, id, Shop.class, loader);
    }

    /**
     * 写入回滚时保留旧详情，提交后按原策略清理。
     * @param id 商铺编号
     */
    @Override
    public void evictShop(Long id) {
        delete(CachePolicy.SHOP, id);
    }
}
