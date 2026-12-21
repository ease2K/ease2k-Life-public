package com.ease2k.review.cache;

import com.ease2k.review.entity.Shop;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 验证缓存竞争与事务提交后的失效行为
 */
class CacheClientTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RedissonClient locks = mock(RedissonClient.class);
    private final RLock lock = mock(RLock.class);
    private final CacheClient client = new CacheClient(redis, locks);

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
