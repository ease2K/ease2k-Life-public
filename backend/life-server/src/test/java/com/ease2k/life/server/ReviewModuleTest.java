package com.ease2k.life.server;

import com.ease2k.life.takeout.constant.ShopStatusMessageConstant;
import com.ease2k.life.takeout.exception.ShopStatusException;
import com.ease2k.life.review.service.TakeoutService;
import com.ease2k.life.review.service.TakeoutStatusClient.Status;
import com.ease2k.life.takeout.service.ShopStatusService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * 不启动外部 HTTP 服务，模拟同一商铺的状态变化与缓存故障。
 */
class ReviewModuleTest {
    /**
     * 未开通不查询，已开通每次直接读外卖服务，故障时不沿用上次结果。
     */
    @Test
    void localStatus() {
        var shop = mock(ShopStatusService.class);
        var service = new TakeoutService(25, "http://127.0.0.1:5174/", new MockEnvironment(),
                new ReviewModule().localShopStatus(shop));
        assertThat(service.status(1)).isEqualTo(Status.DISABLED);
        verifyNoInteractions(shop);
        when(shop.getStatus()).thenReturn(1, 0).thenThrow(new ShopStatusException(ShopStatusMessageConstant.UNAVAILABLE));
        assertThat(service.status(25)).isEqualTo(Status.OPEN);
        assertThat(service.status(25)).isEqualTo(Status.CLOSED);
        assertThat(service.status(25)).isEqualTo(Status.UNKNOWN);
        verify(shop, times(3)).getStatus();
    }
}
