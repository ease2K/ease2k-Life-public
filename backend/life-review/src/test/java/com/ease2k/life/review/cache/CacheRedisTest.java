package com.ease2k.life.review.cache;

import com.ease2k.life.review.mapper.CacheInvalidationMapper;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.entity.ShopType;
import java.util.List;
import org.redisson.Redisson;
import org.redisson.config.Config;
import org.redisson.api.RedissonClient;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static com.ease2k.life.review.cache.CachePolicy.BLOG;

/**
 * 通过 -Dcache.test.port 指定本地独立测试实例，随机键避免跨轮次影响
 */
@Tag("redis")
@EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CacheRedisTest {

    private final String id = UUID.randomUUID().toString();
    private final CachePolicy policy = CachePolicy.SHOP;
    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private RedissonClient locks;
    private CacheClient client;

    /**
     * 只连接显式指定的本机端口
     */
    @BeforeAll
    void connect() {
        factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("cache.test.port"));
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        Config config = new Config();
        config.useSingleServer().setAddress("redis://127.0.0.1:" + Integer.getInteger("cache.test.port"));
        locks = Redisson.create(config);
        client = new CacheClient(redis, locks, org.mockito.Mockito.mock(CacheInvalidationMapper.class));
    }

    /**
     * 释放测试连接
     */
    @AfterAll
    void close() {
        client.shutdown();
        locks.shutdown();
        factory.destroy();
    }

    /**
     * 在独立 Redis 上连续读 100 次只允许回源一次，修改后首次查询必须刷新。
     */
    @Test
    void typeListHits() {
        AtomicInteger loads = new AtomicInteger();
        java.util.function.Supplier<List<ShopType>> source = () ->
                List.of(new ShopType().setName("分类" + loads.incrementAndGet()));
        client.evictTypes();
        for (int i = 0; i < 100; i++) {
            assertThat(client.types(source).getFirst().getName()).isEqualTo("分类1");
        }
        assertThat(loads.get()).isOne();
        client.evictTypes();
        assertThat(client.types(source).getFirst().getName()).isEqualTo("分类2");
        client.evictTypes();
    }

    /**
     * 同一商铺并发冷启动时，仅一个请求执行加载函数
     * @throws Exception 并发任务或请求执行失败
     */
    @Test
    void concurrentMiss() throws Exception {
        AtomicInteger loads = new AtomicInteger();
        CyclicBarrier barrier = new CyclicBarrier(16);
        try (var pool = Executors.newFixedThreadPool(16)) {
            var results = new ArrayList<Future<Shop>>();
            for (int i = 0; i < 16; i++) {
                results.add(pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    return client.query(policy, id, Shop.class, key -> {
                        loads.incrementAndGet();
                        return new Shop().setName("茶馆");
                    });
                }));
            }
            for (var result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS).getName()).isEqualTo("茶馆");
            }
        }
        assertThat(loads.get()).isOne();
        assertThat(redis.hasKey(policy.lockKey(id))).isFalse();
        assertThat(redis.getExpire(policy.key(id))).isBetween(1790L, 1980L);
    }

    /**
     * 同步发起商铺请求，分别统计冷键和热键耗时。真实 Redis 配合固定 50 毫秒模拟回源。
     * @throws Exception 并发请求失败或超时
     */
    @Test
    void shopBurst() throws Exception {
        int concurrency = 64;
        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger loads = new AtomicInteger();
        // 仅统计获取锁对象的次数，实际加锁、解锁均由真实 Redisson 执行。
        RedissonClient counted = mock(RedissonClient.class);
        when(counted.getLock(anyString())).thenAnswer(call -> {
            attempts.incrementAndGet();
            return locks.getLock(call.getArgument(0, String.class));
        });
        CacheClient measured = new CacheClient(redis, counted, org.mockito.Mockito.mock(CacheInvalidationMapper.class));
        long startId = ThreadLocalRandom.current().nextLong(1_000_000_000L, Long.MAX_VALUE - 10);
        try (var pool = Executors.newFixedThreadPool(concurrency)) {
            for (boolean cold : new boolean[]{true, false}) {
                attempts.set(0);
                loads.set(0);
                var latency = new ArrayList<Long>();
                // 首批独立键预热线程池、序列化和连接，避免初始化开销主导尾延迟。
                for (int round = -1; round < 10; round++) {
                    long key = startId + round;
                    var barrier = new CyclicBarrier(concurrency);
                    var futures = new ArrayList<Future<Long>>();
                    for (int i = 0; i < concurrency; i++) {
                        futures.add(pool.submit(() -> {
                            barrier.await(10, TimeUnit.SECONDS);
                            long start = System.nanoTime();
                            Shop shop = measured.loadShop(key, ignored -> {
                                loads.incrementAndGet();
                                java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50));
                                return new Shop().setId(key);
                            });
                            long elapsed = System.nanoTime() - start;
                            assertThat(shop.getId()).isEqualTo(key);
                            return elapsed;
                        }));
                    }
                    for (var future : futures) {
                        latency.add(future.get(10, TimeUnit.SECONDS));
                    }
                    if (round < 0) {
                        assertThat(loads.get()).isEqualTo(cold ? 1 : 0);
                        latency.clear();
                        attempts.set(0);
                        loads.set(0);
                    } else {
                        assertThat(loads.get()).isEqualTo(cold ? round + 1 : 0);
                    }
                }
                Collections.sort(latency);
                System.out.printf("P13 cold=%s requests=%d loads=%d lockAttempts=%d p95=%.2fms p99=%.2fms%n",
                        cold, latency.size(), loads.get(), attempts.get(),
                        latency.get((int) Math.ceil(latency.size() * .95) - 1) / 1e6,
                        latency.get((int) Math.ceil(latency.size() * .99) - 1) / 1e6);
                if (!cold) assertThat(attempts.get()).isZero();
            }
        } finally {
            measured.shutdown();
        }
    }

    /**
     * 更新使旧加载失效后，旧请求不得覆盖数据或删除下一次回填标识
     */
    @Test
    void staleOwner() {
        String key = id + "-updated";
        client.query(policy, key, Shop.class, ignored -> {
            client.delete(policy, key);
            assertThat(locks.getLock(policy.lockKey(key)).isHeldByCurrentThread()).isTrue();
            redis.opsForValue().set(policy.publishKey(key), "next", Duration.ofSeconds(10));
            return new Shop().setName("旧店名");
        });
        assertThat(redis.hasKey(policy.key(key))).isFalse();
        assertThat(redis.opsForValue().get(policy.publishKey(key))).isEqualTo("next");
        assertThat(redis.hasKey(policy.lockKey(key))).isFalse();
    }

    /**
     * 模拟租约丢失后另一线程接管，迟到的解锁不能释放新锁
     */
    @Test
    void lostOwnership() {
        String key = id + "-takeover";
        var lock = locks.getLock(policy.lockKey(key));
        CompletableFuture<Void> release = new CompletableFuture<>();
        CompletableFuture<Void> acquired = new CompletableFuture<>();
        try (var pool = Executors.newSingleThreadExecutor()) {
            try {
                Shop result = client.query(policy, key, Shop.class, ignored -> {
                    lock.forceUnlock();
                    pool.submit(() -> {
                        lock.lock();
                        try {
                            acquired.complete(null);
                            release.join();
                        } finally {
                            lock.unlock();
                        }
                    });
                    acquired.orTimeout(5, TimeUnit.SECONDS).join();
                    return new Shop().setName("旧店名");
                });
                // 查询隔离失锁异常，旧持有者主动解锁仍必须被 Redis 拒绝。
                assertThat(result.getName()).isEqualTo("旧店名");
                assertThat(lock.isHeldByCurrentThread()).isFalse();
                assertThatThrownBy(lock::unlock).isInstanceOf(IllegalMonitorStateException.class);
                assertThat(lock.isLocked()).isTrue();
                assertThat(redis.hasKey(policy.key(key))).isFalse();
            } finally {
                release.complete(null);
            }
        }
    }

    /**
     * 加载失败后立即释放锁，下一次查询可以写入短期空值
     */
    @Test
    void failureAndNegativeCache() {
        String key = id + "-missing";
        assertThatThrownBy(() -> client.query(policy, key, Shop.class, ignored -> {
            throw new IllegalStateException();
        })).isInstanceOf(IllegalStateException.class);
        assertThat(redis.hasKey(policy.lockKey(key))).isFalse();
        assertThat(client.query(policy, key, Shop.class, ignored -> null)).isNull();
        assertThat(redis.opsForValue().get(policy.key(key))).isEmpty();
        assertThat(redis.getExpire(policy.key(key))).isBetween(115L, 120L);
    }

    /**
     * 直接缩短剩余时间，将测试记录置于逻辑过期的宽限期
     * @return 测试记录 ID
     */
    private String staleBlog() {
        String key = UUID.randomUUID().toString();
        redis.opsForValue().set(BLOG.key(key), "{\"title\":\"旧标题\"}", Duration.ofMinutes(1));
        return key;
    }

    /**
     * 冷启动同步回填，新鲜期内直接命中
     */
    @Test
    void logicalColdStart() {
        String key = id + "-cold";
        Blog blog = client.query(BLOG, key, Blog.class, ignored -> new Blog().setTitle("新标题"));
        assertThat(blog.getTitle()).isEqualTo("新标题");
        assertThat(redis.getExpire(BLOG.key(key))).isBetween(1190L, 1260L);
        assertThat(client.query(BLOG, key, Blog.class, ignored -> fail("不应查库"))).isEqualTo(blog);
        assertThat(redis.hasKey(BLOG.lockKey(key))).isFalse();
    }

    /**
     * 暂停后台线程，确认并发访问立即读取旧值且只发起一次重建
     * @throws Exception 并发任务或请求执行失败
     */
    @Test
    void refreshOnce() throws Exception {
        String key = staleBlog();
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Blog> data = new CompletableFuture<>();
        AtomicInteger calls = new AtomicInteger();
        try {
            for (int i = 0; i < 16; i++) {
                Blog result = client.query(BLOG, key, Blog.class, ignored -> {
                    calls.incrementAndGet();
                    started.countDown();
                    return data.orTimeout(5, TimeUnit.SECONDS).join();
                });
                assertThat(result.getTitle()).isEqualTo("旧标题");
            }
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
        } finally {
            data.complete(new Blog().setTitle("新标题"));
        }
        await().until(() -> !redis.hasKey(BLOG.lockKey(key)));
        assertThat(calls.get()).isOne();
        assertThat(client.query(BLOG, key, Blog.class, ignored -> fail("不应查库")).getTitle()).isEqualTo("新标题");
    }

    /**
     * 刷新失败后保留旧数据，后续查无记录时转为短期空值
     */
    @Test
    void retryAfterFailure() {
        String key = staleBlog();
        AtomicInteger attempts = new AtomicInteger();
        Blog result = client.query(BLOG, key, Blog.class, ignored -> {
            attempts.incrementAndGet();
            throw new IllegalStateException();
        });
        assertThat(result.getTitle()).isEqualTo("旧标题");
        await().until(() -> attempts.get() == 1 && !redis.hasKey(BLOG.lockKey(key)));
        assertThat(client.query(BLOG, key, Blog.class, ignored -> null).getTitle()).isEqualTo("旧标题");
        await().until(() -> "".equals(redis.opsForValue().get(BLOG.key(key))));
        assertThat(redis.getExpire(BLOG.key(key))).isBetween(115L, 120L);
        assertThat(client.query(BLOG, key, Blog.class, ignored -> fail("空值不触发刷新"))).isNull();
        assertThat(redis.hasKey(BLOG.lockKey(key))).isFalse();
    }

    /**
     * 关闭独立线程池模拟拒绝提交，不能阻塞读取或遗留锁
     */
    @Test
    void rejectedRefresh() {
        String key = staleBlog();
        CacheClient stopped = new CacheClient(redis, locks, org.mockito.Mockito.mock(CacheInvalidationMapper.class));
        stopped.shutdown();
        Blog result = stopped.query(BLOG, key, Blog.class, ignored -> fail("不应同步回源"));
        assertThat(result.getTitle()).isEqualTo("旧标题");
        assertThat(redis.hasKey(BLOG.lockKey(key))).isFalse();
    }

    /**
     * 重建期间发生更新，旧线程完成后不能重新写入
     */
    @Test
    void invalidateDuringRefresh() {
        String key = staleBlog();
        CountDownLatch invalidated = new CountDownLatch(1);
        client.query(BLOG, key, Blog.class, ignored -> {
            client.delete(BLOG, key);
            invalidated.countDown();
            return new Blog().setTitle("过期结果");
        });
        await().until(() -> invalidated.getCount() == 0 && !redis.hasKey(BLOG.lockKey(key)));
        assertThat(redis.hasKey(BLOG.key(key))).isFalse();
    }
}
