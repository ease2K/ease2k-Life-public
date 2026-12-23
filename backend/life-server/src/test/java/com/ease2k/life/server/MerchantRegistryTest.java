package com.ease2k.life.server;

import com.ease2k.life.merchant.MerchantCatalogService;

import com.ease2k.life.takeout.exception.CacheBusyException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 控制门店状态读取的时间，验证并发菜单查询的边界。
 */
class MerchantRegistryTest {
    private final MerchantCatalogService catalog = mock(MerchantCatalogService.class);
    private final MerchantRegistry registry = new MerchantRegistry(catalog);

    /**
     * 首批查询尚未返回时停用门店，下一批不能沿用旧结果，其他门店可以独立读取。
     * @throws Exception 测试线程等待失败
     */
    @Test
    void queriesAgainAfterDisable() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var old = Optional.of(Set.of("dish3"));
        when(catalog.menuStock(2)).thenAnswer(call -> {
            started.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return old;
        }).thenReturn(Optional.empty());
        when(catalog.menuStock(25)).thenReturn(Optional.of(Set.of()));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> registry.menuStock(2));
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                var later = pool.submit(() -> registry.menuStock(2));
                assertThat(registry.menuStock(25)).contains(Set.of());
                assertThatThrownBy(() -> later.get(100, TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
                release.countDown();
                assertThat(first.get(3, TimeUnit.SECONDS)).isEqualTo(old);
                assertThat(later.get(3, TimeUnit.SECONDS)).isEmpty();
            } finally {
                release.countDown();
            }
        }
        verify(catalog, times(2)).menuStock(2);
    }

    /**
     * 模拟查询失败，下一次请求仍能建立新批次。
     */
    @Test
    void retriesAfterFailure() {
        when(catalog.menuStock(2)).thenThrow(new CacheBusyException()).thenReturn(Optional.of(Set.of()));
        assertThatThrownBy(() -> registry.menuStock(2)).isInstanceOf(CacheBusyException.class);
        assertThat(registry.menuStock(2)).contains(Set.of());
    }
}
