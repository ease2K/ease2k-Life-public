package com.ease2k.life.review;

import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.service.impl.ShopGeoServiceImpl;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import java.util.List;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * 模拟冷启动竞争、失锁和跨经线边界。
 */
class GeoFallbackTest {
    /**
     * 普通坐标保留余量，高纬度及跨日界线只裁剪纬度。
     */
    @Test
    void bounds() {
        var box = ShopMapper.Bounds.around(114, 30, 10000);
        assertThat(box.minY()).isLessThan(29.91);
        assertThat(box.maxY()).isGreaterThan(30.09);
        assertThat(box.minX()).isLessThan(113.896);
        assertThat(box.maxX()).isGreaterThan(114.104);
        for (double x : new double[]{179.99, -179.99}) {
            assertThat(ShopMapper.Bounds.around(x, 30, 5000).minX()).isNull();
        }
        assertThat(ShopMapper.Bounds.around(10, -85, 100).maxX()).isNull();
    }

    /**
     * 等锁超时直接查库，增量同步失锁不误释放。
     * @throws InterruptedException 模拟等待中断
     */
    @Test
    void contention() throws InterruptedException {
        var shops = mock(ShopMapper.class);
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock();
        when(redis.opsForValue()).thenReturn(values);
        var locks = mock(RedissonClient.class);
        var lock = mock(RLock.class);
        when(locks.getLock(anyString())).thenReturn(lock);
        var geo = new ShopGeoServiceImpl(shops, redis, locks);
        when(shops.pendingGeoFlag()).thenReturn(null);
        var result = List.of(new Shop());
        when(shops.nearby(0, null, 114, 30, 100, 0, 5, ShopMapper.Bounds.around(114, 30, 100))).thenReturn(result);
        assertThat(geo.nearby(0, null, 1, 114d, 30d, 100)).isSameAs(result);
        verify(lock).tryLock(2, TimeUnit.SECONDS);
        when(shops.pendingGeoFlag()).thenReturn(1);
        when(lock.tryLock()).thenReturn(true);
        geo.retryChanges();
        verify(lock).isHeldByCurrentThread();
        verify(lock, never()).unlock();
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        doThrow(IllegalMonitorStateException.class).when(lock).unlock();
        geo.retryChanges();
        verify(lock).unlock();
    }
}
