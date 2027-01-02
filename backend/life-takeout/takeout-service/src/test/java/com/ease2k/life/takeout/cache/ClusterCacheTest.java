package com.ease2k.life.takeout.cache;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 模拟节点重启、并发回填和另一节点接管补偿。
 */
class ClusterCacheTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final CacheProtection guard = new CacheProtection(metrics, 6, 4, 2, 100, 5, 1000);
    private final CacheInvalidations queue = new CacheInvalidations(db, guard, metrics);

    /**
     * 模拟集群宿主提供共享 Redis 模板。
     */
    @SuppressWarnings("unchecked")
    private void enableCluster() {
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(redis);
        queue.configureCluster(provider, true);
    }

    /**
     * 失效中的键不读缓存，失效后新读取无法加入旧代次的进行中查询。
     */
    @Test
    @SuppressWarnings("unchecked")
    void fencesLateRefillsAndBypassesOfflineRedis() {
        assertEquals("2:all", queue.readKey("dish:list", "2:all"));
        enableCluster();
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        String pointer = "life:epoch:dish:list::2:all";
        when(values.get(pointer)).thenReturn("before", "before", null, "after")
                .thenThrow(new QueryTimeoutException("模拟超时"));
        when(values.setIfAbsent(eq(pointer), anyString(), eq(Duration.ofMinutes(10)))).thenReturn(false);
        when(db.queryForObject(anyString(), eq(Boolean.class), eq("dish:list"), eq("2:all")))
                .thenReturn(false, true, false);
        assertEquals("2:all:v:before", queue.readKey("dish:list", "2:all"));
        assertNull(queue.readKey("dish:list", "2:all"));
        assertEquals("2:all:v:after", queue.readKey("dish:list", "2:all"));
        assertNull(queue.readKey("dish:list", "2:all"));
    }

    /**
     * 手动触发提交回调，验证旧代次先失效、任务随后确认，下一次读取无需等待定时器。
     */
    @Test
    void immediateConfirmation() {
        enableCluster();
        queue.register("dish", key -> true);
        ValueOperations<String, String> values = mock();
        when(redis.opsForValue()).thenReturn(values);
        when(values.get("life:epoch:dish::1")).thenReturn("before", "after");
        when(redis.delete("life:epoch:dish::1")).thenReturn(true);
        assertEquals("1:v:before", queue.readKey("dish", "1"));
        TransactionSynchronizationManager.initSynchronization();
        try {
            queue.enqueue("dish", "1");
            verify(db, never()).update(startsWith("DELETE"), anyString());
            TransactionSynchronizationManager.getSynchronizations().getFirst()
                    .afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        var order = inOrder(db, redis);
        var id = ArgumentCaptor.forClass(String.class);
        order.verify(db).update(startsWith("INSERT"), id.capture(), eq("dish"), eq("1"));
        order.verify(redis).delete("life:epoch:dish::1");
        order.verify(db).update(startsWith("DELETE"), eq(id.getValue()));
        assertEquals("1:v:after", queue.readKey("dish", "1"));
    }

    /**
     * 数据库确认失败不影响已提交业务，下一轮按原任务编号幂等清理。
     */
    @Test
    void retryFailedConfirmation() {
        enableCluster();
        queue.register("dish", key -> true);
        when(db.update(startsWith("DELETE"), anyString())).thenThrow(new QueryTimeoutException("模拟超时"))
                .thenReturn(1);
        assertDoesNotThrow(() -> queue.enqueue("dish", "1"));
        var id = ArgumentCaptor.forClass(String.class);
        verify(db).update(startsWith("DELETE"), id.capture());
        when(db.queryForList(anyString())).thenReturn(List.of(Map.of(
                "id", id.getValue(), "cache_name", "dish", "cache_key", "1")));
        queue.retry();
        verify(db, times(2)).update(startsWith("DELETE"), eq(id.getValue()));
    }

    /**
     * 模拟唯一连接仍被提交回调占用，验证不等待第二条连接，释放后定时器可以确认。
     */
    @Test
    void fullPoolDefersConfirmation() {
        var pool = mock(com.zaxxer.hikari.HikariDataSource.class);
        var stats = mock(com.zaxxer.hikari.HikariPoolMXBean.class);
        when(db.getDataSource()).thenReturn(pool);
        when(pool.getHikariPoolMXBean()).thenReturn(stats);
        when(pool.getMaximumPoolSize()).thenReturn(1);
        when(stats.getActiveConnections()).thenReturn(1);
        queue.register("dish", key -> true);
        TransactionSynchronizationManager.bindResource(pool, new Object());
        try {
            queue.enqueue("dish", "1");
            verify(db, never()).update(startsWith("DELETE"), anyString());
            verify(stats).getActiveConnections();
        } finally {
            TransactionSynchronizationManager.unbindResource(pool);
        }
        var id = ArgumentCaptor.forClass(String.class);
        verify(db).update(startsWith("INSERT"), id.capture(), eq("dish"), eq("1"));
        when(db.queryForList(anyString())).thenReturn(List.of(Map.of(
                "id", id.getValue(), "cache_name", "dish", "cache_key", "1")));
        queue.retry();
        verify(db).update(startsWith("DELETE"), eq(id.getValue()));
    }

    /**
     * 原键删除未确认或代次失效超时均须保留任务。
     */
    @Test
    void failedEvictionKeepsTask() {
        enableCluster();
        queue.register("dish", key -> false);
        queue.enqueue("dish", "1");
        queue.register("dish", key -> { throw new QueryTimeoutException("模拟删除异常"); });
        queue.enqueue("dish", "1");
        verifyNoInteractions(redis);
        queue.register("dish", key -> true);
        when(redis.delete(anyString())).thenThrow(new QueryTimeoutException("模拟超时"));
        queue.enqueue("dish", "1");
        verify(db, never()).update(startsWith("DELETE"), anyString());
    }

    /**
     * 同键多任务的回滚与成功均不能解除未知结果任务的保护。
     */
    @Test
    void unknownCompletionStaysBlocked() {
        queue.register("dish", key -> true);
        TransactionSynchronizationManager.initSynchronization();
        try {
            for (int i = 0; i < 3; i++) queue.enqueue("dish", "1");
            var callbacks = TransactionSynchronizationManager.getSynchronizations();
            callbacks.get(0).afterCompletion(TransactionSynchronization.STATUS_UNKNOWN);
            callbacks.get(1).afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            callbacks.get(2).afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
            assertTrue(queue.blocked("dish", "1"));
            verify(db).update(startsWith("DELETE"), anyString());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    /**
     * 另一节点没有本机标记也必须实际删除代次，失败保留任务，成功才能确认。
     */
    @Test
    void peerRetriesBeforeAcknowledging() {
        enableCluster();
        queue.register("dish:list", key -> true);
        when(db.queryForList(anyString())).thenReturn(List.of(Map.of(
                "id", "job", "cache_name", "dish:list", "cache_key", "2:all")));
        when(redis.delete("life:epoch:dish:list::2:all")).thenThrow(new QueryTimeoutException("模拟超时"))
                .thenReturn(true);
        queue.retry();
        verify(db, never()).update(startsWith("DELETE"), eq("job"));
        queue.retry();
        verify(redis, times(2)).delete("life:epoch:dish:list::2:all");
        verify(db).update(startsWith("DELETE"), eq("job"));
    }

    /**
     * 阻塞首批检查，后到的 32 个请求合并为下一批，必须读到新代次。
     * @throws Exception 并发任务异常或超时
     */
    @Test
    void coalesceNextBatch() throws Exception {
        enableCluster();
        ValueOperations<String, String> values = mock();
        when(redis.opsForValue()).thenReturn(values);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(values.get(anyString())).thenAnswer(call -> {
            started.countDown();
            assertTrue(release.await(10, TimeUnit.SECONDS));
            return "old";
        }).thenReturn("new");
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> queue.readKey("dish", "1"));
            assertTrue(started.await(5, TimeUnit.SECONDS));
            var next = java.util.stream.IntStream.range(0, 32)
                    .mapToObj(i -> pool.submit(() -> queue.readKey("dish", "1"))).toList();
            try {
                var joined = metrics.counter("takeout.cache.events", "cache", "dish", "event", "epoch_joined");
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (joined.count() < 31 && System.nanoTime() < deadline) Thread.sleep(5);
                assertEquals(31, joined.count());
            } finally {
                release.countDown();
            }
            assertEquals("1:v:old", first.get());
            for (var task : next) assertEquals("1:v:new", task.get());
            verify(db, times(2)).queryForObject(anyString(), eq(Boolean.class), eq("dish"), eq("1"));
        }
    }
}
