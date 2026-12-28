package com.ease2k.life.review.cache;

import com.ease2k.life.review.mapper.CacheInvalidationMapper;
import com.ease2k.life.merchant.entity.Shop;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证缓存竞争与事务提交后的失效行为
 */
class CacheClientTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock();
    private final RedissonClient locks = mock(RedissonClient.class);
    private final RLock lock = mock(RLock.class);
    private final CacheInvalidationMapper tasks = mock();
    private final CacheClient client = new CacheClient(redis, locks, tasks);

    /**
     * 提交时断开 Redis，补偿失败不确认，恢复后仅确认本批任务。
     */
    @Test
    void retryAfterOutage() {
        var keys = List.of("cache:shop:1", "review:publish:cache:shop:1");
        when(redis.delete(keys)).thenThrow(new IllegalStateException("offline"))
                .thenThrow(new IllegalStateException("still offline")).thenReturn(0L);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            client.evictShop(1L);
            verify(tasks).enqueue(keys.getFirst(), keys.getLast());
            TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
        } finally {
            TransactionSynchronizationManager.clear();
        }
        when(tasks.pending()).thenReturn(List.of(new CacheInvalidationMapper.Task(7, keys.getFirst(), keys.getLast())));
        assertThatThrownBy(client::retryInvalidations).isInstanceOf(IllegalStateException.class);
        verify(tasks, never()).acknowledge(anyList());
        client.retryInvalidations();
        verify(tasks).acknowledge(List.of(7L));
    }

    /**
     * 模拟另一个请求在首次读取后已完成回填
     */
    @Test
    void doubleCheck() {
        when(locks.getLock("review:lock:cache:shop:1")).thenReturn(lock);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get("cache:shop:1")).thenReturn(null, "");
        when(lock.tryLock()).thenReturn(true);
        assertThat(client.query(CachePolicy.SHOP, 1L, Shop.class, id -> fail("不应查库"))).isNull();
        verify(lock).unlock();
    }

    /**
     * 暂停本地回源，模拟另一个实例写入新值，等待者应重读缓存且不再竞争锁。
     * @throws Exception 并发查询失败或超时
     */
    @Test
    void waiterReadsUpdatedValue() throws Exception {
        when(locks.getLock("review:lock:cache:shop:1")).thenReturn(lock);
        when(redis.opsForValue()).thenReturn(values);
        // 前两次为持锁者初查与复查，等待者首次未命中，重试时新值已可见。
        when(values.get("cache:shop:1")).thenReturn(null, null, null, "{\"name\":\"新店名\"}");
        when(lock.tryLock()).thenReturn(true);
        var started = new CompletableFuture<Void>();
        var release = new CompletableFuture<Void>();
        try (var pool = Executors.newSingleThreadExecutor()) {
            var owner = pool.submit(() -> client.loadShop(1L, id -> {
                started.complete(null);
                release.join();
                return new Shop().setName("旧店名");
            }));
            try {
                started.get(5, TimeUnit.SECONDS);
                Shop current = client.loadShop(1L, id -> fail("等待者不应回源"));
                assertThat(current.getName()).isEqualTo("新店名");
                verify(lock, times(1)).tryLock();
            } finally {
                release.complete(null);
            }
            assertThat(owner.get(5, TimeUnit.SECONDS).getName()).isEqualTo("旧店名");
        }
    }

    /**
     * 等待耗尽时不能绕过互斥锁访问数据库
     */
    @Test
    void timeout() {
        when(locks.getLock("review:lock:cache:shop:1")).thenReturn(lock);
        when(redis.opsForValue()).thenReturn(values);
        assertThatThrownBy(() -> client.query(CachePolicy.SHOP, 1L, Shop.class, id -> fail("不应查库")))
                .isInstanceOf(QueryTimeoutException.class);
        verify(values, times(21)).get("cache:shop:1");
    }

    /**
     * 事务回滚时不会执行提交回调
     */
    @Test
    void invalidateAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            client.delete(CachePolicy.SHOP, 1L);
            verifyNoInteractions(redis);
            TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
            verify(redis).delete(List.of("cache:shop:1", "review:publish:cache:shop:1"));
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }
}
