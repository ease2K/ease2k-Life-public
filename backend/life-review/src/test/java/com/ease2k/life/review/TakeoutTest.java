package com.ease2k.life.review;

import com.ease2k.life.review.service.TakeoutStatusClient;

import com.ease2k.life.merchant.exception.ShopException;
import com.ease2k.life.review.service.TakeoutService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.net.URI;
import java.util.List;

import static org.mockito.Mockito.*;

import static org.assertj.core.api.Assertions.*;

/**
 * 单店配置与环境隔离
 */
class TakeoutTest {
    /**
     * 本地允许开发服务器，生产环境拒绝本地地址、明文连接和夹带凭据的 URL
     */
    @Test
    void environmentBoundary() {
        var env = new MockEnvironment();
        var client = mock(TakeoutStatusClient.class);
        when(client.read(any())).thenReturn(TakeoutStatusClient.Status.OPEN);
        String dev = "http://127.0.0.1:5174/";
        assertThat(new TakeoutService(1, dev, env, client).destination(1)).isEqualTo(dev);
        verify(client).read(URI.create("http://127.0.0.1:5174/user/shop/status"));
        env.setActiveProfiles("prod");
        for (String url : List.of(dev, "https://localhost/h5/", "", "bad url", "javascript:void(0)",
                "http://example.org/h5/", "https://user@example.org/", "https://example.org/?token=x")) {
            var service = new TakeoutService(1, url, env, client);
            assertThat(service.services(1)).isEmpty();
            assertThatThrownBy(() -> service.destination(1)).isInstanceOf(ShopException.class);
        }
        String online = "https://example.org/h5/";
        assertThat(new TakeoutService(0, online, env, client).services(1)).isEmpty();
        var enabled = new TakeoutService(2, online, env, client);
        assertThat(enabled.services(1)).isEmpty();
        assertThat(enabled.destination(2)).isEqualTo(online);
        verify(client).read(URI.create("https://example.org/user/shop/status"));
        env.setProperty("review.takeout.status-url", "http://127.0.0.1:8080/user/shop/status");
        assertThat(new TakeoutService(2, online, env, client).status(2)).isEqualTo(TakeoutStatusClient.Status.UNKNOWN);
    }
}
