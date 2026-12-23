package com.ease2k.life.takeout.cache;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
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
}
